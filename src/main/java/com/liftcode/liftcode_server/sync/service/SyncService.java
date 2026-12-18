package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exception.UnauthenticatedException;
import com.liftcode.liftcode_server.sync.domain.DeviceStateId;
import com.liftcode.liftcode_server.sync.domain.SyncChangeLog;
import com.liftcode.liftcode_server.sync.domain.SyncDeviceState;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.initial.InitialSyncResponse;
import com.liftcode.liftcode_server.sync.dto.pull.PullChange;
import com.liftcode.liftcode_server.sync.dto.pull.PullOperation;
import com.liftcode.liftcode_server.sync.dto.pull.PullRequest;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.pull.PullResponse;
import com.liftcode.liftcode_server.sync.dto.push.*;
import com.liftcode.liftcode_server.sync.repository.SyncChangeLogRepository;
import com.liftcode.liftcode_server.sync.repository.SyncDeviceStateRepository;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;

/**
 * Pushes a device's changes to the server and pulls the changes that devices pushed. Each resource type has a
 * {@link SyncHandler} that checks the versions of its changes and applies them. Rules that span several resources,
 * such as those of one workout, are checked by a {@link SyncRules}, which sees all the changes of an operation. This
 * service runs them in one transaction.
 */
@Slf4j
@Service
@Transactional(readOnly = true)
public class SyncService {

    /** PostgreSQL takes at most 65,535 parameters in a statement, and each ID is one. */
    private static final int MAX_IDS_PER_READ = 10_000;
    /** The most operations one push may carry. The app sends at most 100 at a time (its PUSH_BATCH_SIZE). */
    static final int MAX_OPERATIONS_PER_PUSH = 100;

    /** How long the change log keeps the values of an entry. A device that pulls more often than this misses none. */
    private static final Duration CHANGE_LOG_RETENTION = Duration.ofDays(30);

    private final SyncChangeLogRepository syncChangeLogRepository;
    private final SyncDeviceStateRepository syncDeviceStateRepository;
    private final UserRepository userRepository;
    private final EntityManager entityManager;
    private final Map<SyncResourceType, SyncHandler> handlers;
    private final List<SyncRules> rules;

    SyncService(SyncChangeLogRepository syncChangeLogRepository,
                       SyncDeviceStateRepository syncDeviceStateRepository,
                       UserRepository userRepository,
                       EntityManager entityManager,
                       List<SyncHandler> handlers,
                       List<SyncRules> rules) {
        this.syncChangeLogRepository = syncChangeLogRepository;
        this.syncDeviceStateRepository = syncDeviceStateRepository;
        this.userRepository = userRepository;
        this.entityManager = entityManager;
        this.handlers = handlers.stream()
                .flatMap(handler -> handler.resourceTypes().stream().map(type -> Map.entry(type, handler)))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        this.rules = List.copyOf(rules);
    }

    /**
     * Applies the operations in order and returns a result for each. An operation with a conflict applies nothing,
     * and the push stops there: the operations before it stay applied, and the client pulls before it sends the
     * rest again. A request the server can never apply throws {@link InvalidRequestException}, which rolls back
     * the whole push. An operation that was already applied returns its stored result, so a client can retry.
     */
    @Transactional
    public PushResponse push(UUID userId, PushRequest request) {
        if (request.deviceId() == null) {
            throw new InvalidRequestException("Device ID is required");
        }
        if (request.operations() == null || request.operations().size() > MAX_OPERATIONS_PER_PUSH) {
            throw new InvalidRequestException("A push must carry 0 to " + MAX_OPERATIONS_PER_PUSH + " operations");
        }

        // 같은 사용자의 push 를 직렬화한다. 다른 push 는 이 트랜잭션이 끝날 때까지 여기서 기다린다.
        User user = userRepository.findForUpdateById(userId).orElseThrow(
                () -> new UnauthenticatedException("The user was deleted"));

        List<PushResult> results = new ArrayList<>();

        for (PushOperation operation : request.operations()) {

            // 클라이언트가 응답을 받지 못하고 재시도한 경우, 해당 operation 의 응답 결과를 재반환
            Optional<SyncChangeLog> appliedLog =
                    syncChangeLogRepository.findByUserAndOperationId(user, operation.operationId());
            if (appliedLog.isPresent()) {
                results.add(appliedResult(appliedLog.get()));
                continue;
            }

            List<ParsedChange> changes = parseChanges(operation);

            List<ResourceVersion> conflicts = findConflicts(user, changes);
            if (!conflicts.isEmpty()) {
                results.add(new PushResult(operation.operationId(), CONFLICT, null, conflicts));
                break;
            }
            results.add(apply(user, request.deviceId(), operation, changes));
        }

        return new PushResponse(results);
    }

    /**
     * Returns everything the user has, for a device that has none of it: one that signs in for the first time, or
     * again after a sign-out or with another account. The device replaces its local data with the resources and pulls
     * from {@code lastSequence} on. The resources come from the tables, not from the change log, so they are complete
     * even when the values of old entries are cleared.
     */
    @Transactional
    public InitialSyncResponse readAll(UUID userId) {
        // A push takes this lock in exclusive mode, so none commits between the reads below. If one did, lastSequence
        // could cover a change that the resources lack, and the device would never receive it.
        User user = userRepository.findForShareById(userId).orElseThrow(
                () -> new UnauthenticatedException("The user was deleted"));

        List<PullResource> resources = new ArrayList<>();
        // In declaration order, a parent comes before its children.
        for (SyncResourceType type : SyncResourceType.values()) {
            SyncHandler handler = handlers.get(type);
            // Nothing is stored of a type without a handler.
            if (handler == null) {
                continue;
            }
            List<UUID> ids = handler.findIds(user, type);
            if (ids.isEmpty()) {
                continue;
            }
            Map<UUID, PullResource> states = readStates(handler, user, type, ids).stream()
                    .collect(Collectors.toMap(PullResource::resourceId, Function.identity()));
            ids.forEach(id -> resources.add(states.get(id)));
        }
        return new InitialSyncResponse(syncChangeLogRepository.findLatestSequence(user), resources);
    }

    /**
     * Returns the change log entries after the device's cursor, with the current state of each resource they
     * changed. The device's own entries come back too, so it can drop queued operations whose push response it
     * never received. Rejects a cursor before a cleared entry, because the device would miss that change without
     * knowing it. Such a device needs a first sync.
     */
    @Transactional
    public PullResponse pull(UUID userId, PullRequest request) {
        UUID deviceId = request.deviceId();
        Long afterSequence = request.afterSequence();
        if (deviceId == null) {
            throw new InvalidRequestException("Device ID is required");
        }
        if (afterSequence == null || afterSequence < 0) {
            throw new InvalidRequestException("After sequence must be zero or greater: " + afterSequence);
        }

        // No push commits between the reads below. A shared lock would do for that, but clearing old entries updates
        // this row, and two pulls that both hold a shared lock would then wait for each other.
        User user = userRepository.findForUpdateById(userId).orElseThrow(
                () -> new UnauthenticatedException("The user was deleted"));

        if (afterSequence > syncChangeLogRepository.findLatestSequence(user)) {
            throw new InvalidRequestException("After sequence is ahead of the change log: " + afterSequence);
        }
        if (afterSequence < user.getPrunedSequence()) {
            throw new InvalidRequestException("After sequence is behind the cleared change log: " + afterSequence);
        }

        recordPulledSequence(user, deviceId, afterSequence);

        List<SyncChangeLog> pullSyncChangeLogs = syncChangeLogRepository.findPullSequences(user, afterSequence);
        List<PullOperation> operations = pullSyncChangeLogs.stream()
                .map(SyncService::toPullOperation)
                .toList();
        long lastSequence = pullSyncChangeLogs.isEmpty()
                ? afterSequence
                : pullSyncChangeLogs.getLast().getSequence();

        PullResponse response = new PullResponse(lastSequence, operations, readResources(user, pullSyncChangeLogs));
        pruneChangeLog(user, afterSequence);
        return response;
    }

    /**
     * Clears the values of the user's entries older than {@link #CHANGE_LOG_RETENTION}, up to the cursor the device
     * sent. It may not receive the entries after it, which this pull returns, and has to be able to ask for them
     * again. The entries stay, because a push recognizes a retried operation by its entry.
     */
    private void pruneChangeLog(User user, long afterSequence) {
        long prunedSequence = user.getPrunedSequence();
        Instant createdBefore = Instant.now().minus(CHANGE_LOG_RETENTION);
        syncChangeLogRepository.findLatestSequenceBefore(user, afterSequence, createdBefore)
                .filter(sequence -> sequence > prunedSequence)
                .ifPresent(sequence -> {
                    syncChangeLogRepository.clearValues(user.getId(), prunedSequence, sequence);
                    userRepository.updatePrunedSequence(user, sequence);
                });
    }

    /** Creates the device's state on its first pull, and rejects a cursor that moved backwards. */
    private void recordPulledSequence(User user, UUID deviceId, long afterSequence) {
        Instant now = Instant.now();
        DeviceStateId deviceStateId = new DeviceStateId(user.getId(), deviceId);
        SyncDeviceState deviceState = syncDeviceStateRepository.findById(deviceStateId)
                .orElseGet(() -> syncDeviceStateRepository.save(new SyncDeviceState(deviceStateId, user, null, now)));

        try {
            deviceState.markPulled(afterSequence, now);
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException(
                    "After sequence is behind the device's last pull: " + afterSequence);
        }
    }

    private static PullOperation toPullOperation(SyncChangeLog changeLog) {
        List<PullChange> changes = changeLog.getChanges().stream()
                .map(change -> new PullChange(
                        change.resourceType(),
                        change.resourceId(),
                        change.changeKind(),
                        change.version(),
                        change.values()))
                .toList();

        return new PullOperation(
                changeLog.getSequence(),
                changeLog.getOperationId(),
                changeLog.getDeviceId(),
                changeLog.getOccurredAt(),
                changes);
    }

    /** Reads the states a limited number of IDs at a time. The user's lock keeps the reads at one point in time. */
    private static List<PullResource> readStates(SyncHandler handler, User user, SyncResourceType type, List<UUID> ids) {
        List<PullResource> states = new ArrayList<>();
        for (int from = 0; from < ids.size(); from += MAX_IDS_PER_READ) {
            int to = Math.min(from + MAX_IDS_PER_READ, ids.size());
            states.addAll(handler.readStates(user, type, ids.subList(from, to)));
        }
        return states;
    }

    /**
     * Returns one current state for each resource the entries changed, in the order they first appear.
     * A resource that still exists gets its stored state from its handler. A deleted one gets its
     * state from its last {@code DELETE} in the entries, since deletes keep no tombstone.
     * <p>
     * A child row that the database deleted along with its parent, such as a program item, has neither
     * a row nor a {@code DELETE}, and gets no state. The parent's {@code DELETE} comes later than the child's
     * changes, so it is in the same entries, and the client deletes the child along with the parent.
     */
    private List<PullResource> readResources(User user, List<SyncChangeLog> changeLogs) {
        Set<ResourceKey> changedResources = new LinkedHashSet<>();
        Map<ResourceKey, PullResource> deletedStates = new HashMap<>();

        for (SyncChangeLog changeLog : changeLogs) {
            for (SyncChange change : changeLog.getChanges()) {
                ResourceKey key = new ResourceKey(change.resourceType(), change.resourceId());
                changedResources.add(key);
                if (change.changeKind() == DELETE) {
                    deletedStates.put(key, PullResource.deleted(
                            change.resourceType(), change.resourceId(), change.version(), changeLog.getOccurredAt()));
                }
            }
        }

        Map<SyncResourceType, List<UUID>> idsByType = changedResources.stream()
                .collect(Collectors.groupingBy(
                        ResourceKey::resourceType,
                        LinkedHashMap::new,
                        Collectors.mapping(ResourceKey::resourceId, Collectors.toList())));

        Map<ResourceKey, PullResource> existingStates = new HashMap<>();
        idsByType.forEach((type, ids) -> {
            SyncHandler handler = handlers.get(type);
            if (handler == null) {
                throw new IllegalStateException("No handler for a logged resource type: " + type);
            }
            for (PullResource state : readStates(handler, user, type, ids)) {
                existingStates.put(new ResourceKey(state.resourceType(), state.resourceId()), state);
            }
        });

        List<PullResource> resources = new ArrayList<>();
        for (ResourceKey key : changedResources) {
            PullResource state = existingStates.containsKey(key) ? existingStates.get(key) : deletedStates.get(key);
            // 행도 DELETE 도 없으면 부모를 지울 때 DB 가 함께 지운 하위 자원이다. 클라이언트도 부모 DELETE 로 함께 지운다.
            if (state == null) {
                continue;
            }
            resources.add(state);
        }
        return resources;
    }

    /**
     * Validates each change in the operation and reads its values into a typed record.
     * An operation may change each resource only once, so every base version refers to the stored state.
     */
    private List<ParsedChange> parseChanges(PushOperation operation) {
        List<ParsedChange> changes = new ArrayList<>();
        Set<ResourceKey> resources = new HashSet<>();

        for (PushChange pushChange : operation.changes()) {
            if (!resources.add(new ResourceKey(pushChange.resourceType(), pushChange.resourceId()))) {
                throw new InvalidRequestException(
                        "Duplicate resource in operation: " + pushChange.resourceType() + " " + pushChange.resourceId());
            }

            SyncHandler handler = handlers.get(pushChange.resourceType());
            if (handler == null) {
                throw new InvalidRequestException(
                        "Unsupported change: " + pushChange.resourceType() + " " + pushChange.changeKind());
            }
            changes.add(handler.parse(pushChange));
        }

        return changes;
    }

    /**
     * Returns the conflicts of an operation: first the stale base versions, which each handler finds among its
     * changes with one lookup, then the rules that the operation would break together with stored resources.
     */
    private List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        Map<SyncResourceType, List<ParsedChange>> changesByType = changes.stream()
                .collect(Collectors.groupingBy(
                        change -> change.pushChange().resourceType(), LinkedHashMap::new, Collectors.toList()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        changesByType.forEach((type, group) -> conflicts.addAll(handlers.get(type).findConflicts(user, group)));
        if (!conflicts.isEmpty()) {
            return conflicts;
        }
        rules.forEach(rule -> conflicts.addAll(rule.findConflicts(user, changes)));
        return conflicts;
    }

    /** Applies an operation that has no conflict, and records its changes as one change log entry. */
    private PushResult apply(User user, UUID deviceId, PushOperation operation, List<ParsedChange> changes) {
        StoredParents storedParents = findStoredParents(changes);
        List<SyncChange> syncChanges = new ArrayList<>();
        for (ParsedChange change : inApplyOrder(changes)) {
            handlers.get(change.pushChange().resourceType()).apply(user, change, storedParents)
                    .ifPresent(syncChanges::add);
            // 변경마다 DB 에 쓴다. 한 번에 flush 하면 Hibernate 가 insert 를 delete 보다 먼저 실행해서, 앞에서 지운
            // 행의 정렬 키를 쓰는 생성이 유니크 제약에 걸린다.
            entityManager.flush();
        }

        SyncChangeLog changeLog = syncChangeLogRepository.save(new SyncChangeLog(
                user,
                operation.operationId(),
                deviceId,
                operation.occurredAt(),
                Instant.now(),
                syncChanges));

        return appliedResult(changeLog);
    }

    /**
     * Finds which parents of the operation's creates are stored before it is applied. Only a delete can remove a
     * parent while the operation is applied, so an operation without one needs no lookup.
     */
    private StoredParents findStoredParents(List<ParsedChange> changes) {
        boolean deletes = changes.stream().anyMatch(change -> change.pushChange().changeKind() == SyncChangeKind.DELETE);
        if (!deletes) {
            return StoredParents.NONE;
        }
        Map<SyncResourceType, Set<UUID>> parentIds = new LinkedHashMap<>();
        for (ParsedChange change : changes) {
            for (ResourceKey parent : handlers.get(change.pushChange().resourceType()).parentsOf(change)) {
                parentIds.computeIfAbsent(parent.resourceType(), type -> new HashSet<>()).add(parent.resourceId());
            }
        }
        Set<ResourceKey> stored = new HashSet<>();
        parentIds.forEach((type, ids) -> handlers.get(type).findStoredIds(ids)
                .forEach(id -> stored.add(new ResourceKey(type, id))));
        return new StoredParents(stored);
    }

    /**
     * Orders the changes so that a parent is applied before the children that reference it, whatever order
     * the client sent them in. A handler can then find a parent created earlier in the same operation.
     * {@link SyncResourceType} declares each parent type before its children. Within a type, deletes come first, so
     * a row created in place of a deleted one, with its key or sort key, does not meet the deleted row in a unique
     * constraint. The sort is stable, so the other changes of one type keep the order the client sent them in.
     */
    private static List<ParsedChange> inApplyOrder(List<ParsedChange> changes) {
        return changes.stream()
                .sorted(Comparator.comparing((ParsedChange change) -> change.pushChange().resourceType())
                        .thenComparing(change -> change.pushChange().changeKind() != DELETE))
                .toList();
    }

    /** Builds the result from the change log entry, so a retried operation gets the result it got the first time. */
    private static PushResult appliedResult(SyncChangeLog changeLog) {
        List<ResourceVersion> resources = changeLog.getChanges().stream()
                .map(change -> new ResourceVersion(change.resourceType(), change.resourceId(), change.version()))
                .toList();

        return new PushResult(changeLog.getOperationId(), APPLIED, changeLog.getSequence(), resources);
    }
}
