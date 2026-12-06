package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.SyncChangeLog;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.*;
import com.liftcode.liftcode_server.sync.repository.SyncChangeLogRepository;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.dto.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.PushStatus.CONFLICT;

@Slf4j
@Service
@Transactional(readOnly = true)
public class SyncService {

    private final SyncChangeLogRepository syncChangeLogRepository;
    private final UserRepository userRepository;
    private final Map<SyncResourceType, SyncHandler> handlers;

    SyncService(SyncChangeLogRepository syncChangeLogRepository,
                       UserRepository userRepository,
                       List<SyncHandler> handlers) {
        this.syncChangeLogRepository = syncChangeLogRepository;
        this.userRepository = userRepository;
        this.handlers = handlers.stream()
                .collect(Collectors.toMap(SyncHandler::resourceType, Function.identity()));
    }

    @Transactional
    public PushResponse push(UUID userId, PushRequest request) {

        // 같은 사용자의 push 를 직렬화한다. 다른 push 는 이 트랜잭션이 끝날 때까지 여기서 기다린다.
        User user = userRepository.findForUpdateById(userId).orElseThrow(
                () -> new IllegalStateException("User not found: " + userId));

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

    private record ResourceKey(SyncResourceType resourceType, UUID resourceId) {}

    /** Groups the changes by resource type, so each handler checks its changes with one lookup. */
    private List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        Map<SyncResourceType, List<ParsedChange>> changesByType = changes.stream()
                .collect(Collectors.groupingBy(
                        change -> change.pushChange().resourceType(), LinkedHashMap::new, Collectors.toList()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        changesByType.forEach((type, group) -> conflicts.addAll(handlers.get(type).findConflicts(user, group)));
        return conflicts;
    }

    private PushResult apply(User user, UUID deviceId, PushOperation operation, List<ParsedChange> changes) {
        List<SyncChange> syncChanges = new ArrayList<>();
        for (ParsedChange change : changes) {
            syncChanges.add(handlers.get(change.pushChange().resourceType()).apply(user, change));
        }

        SyncChangeLog changeLog = syncChangeLogRepository.save(new SyncChangeLog(
                user,
                operation.operationId(),
                deviceId,
                operation.occurredAt(),
                syncChanges));

        return appliedResult(changeLog);
    }

    private static PushResult appliedResult(SyncChangeLog changeLog) {
        List<ResourceVersion> resources = changeLog.getChanges().stream()
                .map(change -> new ResourceVersion(change.resourceType(), change.resourceId(), change.version()))
                .toList();

        return new PushResult(changeLog.getOperationId(), APPLIED, changeLog.getSequence(), resources);
    }
}
