package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.program.repository.ProgramRepository;
import com.liftcode.liftcode_server.sync.domain.SyncChangeLog;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.*;
import com.liftcode.liftcode_server.sync.repository.SyncChangeLogRepository;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.*;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.dto.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.PushStatus.CONFLICT;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SyncService {

    private final SyncChangeLogRepository syncChangeLogRepository;
    private final UserRepository userRepository;
    private final ProgramRepository programRepository;
    private final SyncValuesReader valuesReader;

    public sealed interface ParsedChange permits ProgramCreation, ProgramUpdate, ProgramDelete {
        PushChange pushChange();
    }

    private record ProgramCreation(
            PushChange pushChange,
            ProgramCreationValues parsedValues) implements ParsedChange {}
    public record ProgramCreationValues(String name, Instant progressStartedAt) {}

    private record ProgramUpdate(
            PushChange pushChange,
            ProgramUpdateValues parsedValues) implements ParsedChange {}
    private record ProgramUpdateValues(@Nullable String name, @Nullable Instant progressStartedAt) {}

    private record ProgramDelete(
            PushChange pushChange) implements ParsedChange {}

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

            if (pushChange.resourceType() == PROGRAM) {
                switch (pushChange.changeKind()) {
                    case CREATE -> {
                        if (pushChange.baseVersion() != null) {
                            throw new InvalidRequestException(
                                    "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                        }
                        ProgramCreationValues parsedValues = valuesReader.readAll(pushChange.values(), ProgramCreationValues.class);
                        requireValidProgramName(parsedValues.name());
                        changes.add(new ProgramCreation(pushChange, parsedValues));
                    }
                    case UPDATE -> {
                        if (pushChange.baseVersion() == null) {
                            throw new InvalidRequestException(
                                    "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                        }
                        ProgramUpdateValues parsedValues = valuesReader.readPartial(pushChange.values(), ProgramUpdateValues.class);
                        if (parsedValues.name() != null) {
                            requireValidProgramName(parsedValues.name());
                        }
                        changes.add(new ProgramUpdate(pushChange, parsedValues));
                    }
                    case DELETE -> {
                        if (pushChange.baseVersion() == null) {
                            throw new InvalidRequestException(
                                    "A delete must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                        }
                        if (pushChange.values() != null) {
                            throw new InvalidRequestException(
                                    "A delete must not have values: " + pushChange.resourceType() + " " + pushChange.resourceId());
                        }
                        changes.add(new ProgramDelete(pushChange));
                    }
                    case null, default -> throw new InvalidRequestException(
                            "Unsupported change: " + pushChange.resourceType() + " " + pushChange.changeKind());
                }
            } else {
                throw new InvalidRequestException(
                        "Unsupported change: " + pushChange.resourceType() + " " + pushChange.changeKind());
            }
        }

        return changes;
    }

    private record ResourceKey(SyncResourceType resourceType, UUID resourceId) {}

    /**
     * Applies the database check on program names before any write, so an invalid name returns 400
     * instead of failing on the constraint. PostgreSQL's {@code trim} removes only spaces, and its
     * {@code length} counts characters rather than UTF-16 code units.
     */
    private static void requireValidProgramName(String name) {
        String trimmed = name.replaceAll("^ +| +$", "");
        int length = trimmed.codePointCount(0, trimmed.length());
        if (length < 1 || length > Program.MAX_NAME_LENGTH) {
            throw new InvalidRequestException(
                    "Field 'name' must be 1 to %d characters long without surrounding spaces"
                            .formatted(Program.MAX_NAME_LENGTH));
        }
    }

    private List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<ResourceVersion> conflicts = new ArrayList<>();

        List<UUID> programIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();

        Map<UUID, Program> existingPrograms = programRepository.findAllById(programIds).stream()
                .collect(Collectors.toMap(Program::getId, Function.identity()));

        // create
        List<UUID> createdProgramIds = changes.stream()
                .filter(change -> change.pushChange().changeKind() == CREATE)
                .map(change -> change.pushChange().resourceId())
                .toList();

        for (UUID programId : createdProgramIds) {
            Program existing = existingPrograms.get(programId);
            if (existing == null) {
                continue;
            }
            if (!existing.getUser().getId().equals(user.getId())) {
                throw new InvalidRequestException("Resource belongs to another user: " + PROGRAM + " " + programId);
            }
            conflicts.add(new ResourceVersion(PROGRAM, existing.getId(), existing.getVersion()));
        }

        // update
        List<PushChange> updates = changes.stream()
                .map(ParsedChange::pushChange)
                .filter(pushChange -> pushChange.changeKind() == UPDATE)
                .toList();

        for (PushChange update : updates) {
            UUID programId = update.resourceId();
            Program existing = existingPrograms.get(programId);
            if (existing == null) {
                throw new InvalidRequestException("Program not found: " + programId);
            }
            if (!existing.getUser().getId().equals(user.getId())) {
                throw new InvalidRequestException("Resource belongs to another user: " + PROGRAM + " " + programId);
            }
            if (!existing.getVersion().equals(update.baseVersion())) {
                conflicts.add(new ResourceVersion(PROGRAM, programId, existing.getVersion()));
            }
        }

        // delete
        List<PushChange> deletes = changes.stream()
                .map(ParsedChange::pushChange)
                .filter(pushChange -> pushChange.changeKind() == DELETE)
                .toList();

        for (PushChange delete : deletes) {
            UUID programId = delete.resourceId();
            Program existing = existingPrograms.get(programId);
            if (existing == null) {
                throw new InvalidRequestException("Program not found: " + programId);
            }
            if (!existing.getUser().getId().equals(user.getId())) {
                throw new InvalidRequestException("Resource belongs to another user: " + PROGRAM + " " + programId);
            }
            if (!existing.getVersion().equals(delete.baseVersion())) {
                conflicts.add(new ResourceVersion(PROGRAM, programId, existing.getVersion()));
            }
        }

        return conflicts;
    }

    private PushResult apply(User user, UUID deviceId, PushOperation operation, List<ParsedChange> changes) {
        List<SyncChange> syncChanges = new ArrayList<>();

        for (ParsedChange change : changes) {

            switch (change) {
                case ProgramCreation creation -> {
                    PushChange pushChange = creation.pushChange();
                    ProgramCreationValues parsedValues = creation.parsedValues();

                    Program program = programRepository.save(
                            new Program(
                                    pushChange.resourceId(),
                                    user,
                                    parsedValues.name(),
                                    parsedValues.progressStartedAt()));

                    syncChanges.add(new SyncChange(
                            pushChange.resourceType(),
                            pushChange.resourceId(),
                            pushChange.changeKind(),
                            program.getVersion(),
                            pushChange.values()
                    ));
                }
                case ProgramUpdate update -> {
                    PushChange pushChange = update.pushChange();
                    ProgramUpdateValues parsedValues = update.parsedValues();

                    Program program = programRepository.findById(pushChange.resourceId())
                            .orElseThrow(() -> new InvalidRequestException(
                                    "Program not found: " + pushChange.resourceId()));

                    if (parsedValues.name != null) {
                        program.changeName(parsedValues.name);
                    }
                    if (parsedValues.progressStartedAt != null) {
                        program.updateProgressStartedAt(parsedValues.progressStartedAt);
                    }
                    programRepository.flush();

                    syncChanges.add(new SyncChange(
                            pushChange.resourceType(),
                            pushChange.resourceId(),
                            pushChange.changeKind(),
                            program.getVersion(),
                            pushChange.values()
                    ));
                }
                case ProgramDelete delete -> {
                    PushChange pushChange = delete.pushChange();
                    programRepository.deleteById(pushChange.resourceId());

                    syncChanges.add(new SyncChange(
                            pushChange.resourceType(),
                            pushChange.resourceId(),
                            pushChange.changeKind(),
                            pushChange.baseVersion() + 1,
                            null
                    ));
                }
            }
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
