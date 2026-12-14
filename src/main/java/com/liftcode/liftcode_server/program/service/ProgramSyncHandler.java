package com.liftcode.liftcode_server.program.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.program.dto.ProgramState;
import com.liftcode.liftcode_server.program.repository.ProgramRepository;
import com.liftcode.liftcode_server.program.service.ProgramChange.Creation;
import com.liftcode.liftcode_server.program.service.ProgramChange.CreationValues;
import com.liftcode.liftcode_server.program.service.ProgramChange.Deletion;
import com.liftcode.liftcode_server.program.service.ProgramChange.Update;
import com.liftcode.liftcode_server.program.service.ProgramChange.UpdateValues;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.StoredParents;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;

/**
 * Handles {@code PROGRAM} for sync. For a push, validates each change, checks the changes against
 * the stored programs, and applies them. For a pull, reads the stored programs as states.
 * {@link SyncService} calls it inside its transaction.
 */
@Component
@RequiredArgsConstructor
class ProgramSyncHandler implements SyncHandler {

    private final ProgramRepository programRepository;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return PROGRAM;
    }

    @Override
    public ProgramChange parse(PushChange pushChange) {
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                CreationValues parsedValues = valuesReader.readAll(pushChange.values(), CreationValues.class);
                return new Creation(pushChange, new CreationValues(
                        trimProgramName(parsedValues.name()), parsedValues.progressStartedAt()));
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                UpdateValues parsedValues = valuesReader.readAll(pushChange.values(), UpdateValues.class);
                return new Update(pushChange, new UpdateValues(
                        trimProgramName(parsedValues.name()), parsedValues.progressStartedAt()));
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
                return new Deletion(pushChange);
            }
            case null, default -> throw new InvalidRequestException(
                    "Unsupported change: " + pushChange.resourceType() + " " + pushChange.changeKind());
        }
    }

    /**
     * Applies the database check on program names before any write, so an invalid name returns 400
     * instead of failing on the constraint. PostgreSQL's {@code trim} removes only spaces, and its
     * {@code length} counts characters rather than UTF-16 code units.
     */
    private static String trimProgramName(String name) {
        String trimmed = StringUtils.trimTrailingCharacter(StringUtils.trimLeadingCharacter(name, ' '), ' ');
        int length = trimmed.codePointCount(0, trimmed.length());
        if (length < 1 || length > Program.MAX_NAME_LENGTH) {
            throw new InvalidRequestException(
                    "Field 'name' must be 1 to %d characters long without surrounding spaces"
                            .formatted(Program.MAX_NAME_LENGTH));
        }
        return trimmed;
    }

    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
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

    @Override
    public Optional<SyncChange> apply(User user, ParsedChange change, StoredParents storedParents) {
        switch (change) {
            case Creation creation -> {
                PushChange pushChange = creation.pushChange();
                CreationValues parsedValues = creation.parsedValues();

                Program program = programRepository.save(
                        new Program(
                                pushChange.resourceId(),
                                user,
                                parsedValues.name(),
                                parsedValues.progressStartedAt()));

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        program.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                UpdateValues parsedValues = update.parsedValues();

                Program program = programRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Program not found: " + pushChange.resourceId()));

                UpdateValues storedValues = UpdateValues.of(program);
                program.changeName(parsedValues.name());
                program.updateProgressStartedAt(parsedValues.progressStartedAt());
                // The version is incremented at flush, and unchanged values leave it as it was.
                programRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        program.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues)));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                programRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            default -> throw new IllegalArgumentException(
                    "Not a program change: " + change.pushChange().resourceType());
        }
    }

    @Override
    public Set<UUID> findStoredIds(Collection<UUID> ids) {
        return programRepository.findAllById(ids).stream().map(Program::getId).collect(Collectors.toSet());
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // ID 는 이 사용자의 change log 에서 왔지만, 삭제된 ID 를 다른 사용자가 다시 만들었을 수 있어 소유자를 확인한다.
        return programRepository.findAllById(resourceIds).stream()
                .filter(program -> program.getUser().getId().equals(user.getId()))
                .map(program -> PullResource.existing(
                        PROGRAM,
                        program.getId(),
                        program.getVersion(),
                        new ProgramState(program.getName(), program.getProgressStartedAt())))
                .toList();
    }
}
