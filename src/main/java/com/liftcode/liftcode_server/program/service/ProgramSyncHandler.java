package com.liftcode.liftcode_server.program.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.program.domain.ProgramSelection;
import com.liftcode.liftcode_server.program.dto.ProgramSelectionState;
import com.liftcode.liftcode_server.program.dto.ProgramState;
import com.liftcode.liftcode_server.program.repository.ProgramRepository;
import com.liftcode.liftcode_server.program.repository.ProgramSelectionRepository;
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
import com.liftcode.liftcode_server.sync.service.ResourceKey;
import com.liftcode.liftcode_server.sync.service.StoredParents;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import jakarta.annotation.Nullable;
import jakarta.persistence.EntityManager;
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
import java.util.stream.Stream;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_SELECTION;

/**
 * Handles {@code PROGRAM} for sync. For a push, validates each change, checks the changes against
 * the stored programs, and applies them. For a pull, reads the stored programs as states.
 * {@link SyncService} calls it inside its transaction.
 * <p>
 * Also handles {@code PROGRAM_SELECTION}, the program the user is following. A user has at most one selection, which
 * {@link ProgramSyncRules} checks when one is created. The selected program may be created in the same operation. Deleting
 * it empties the selection in the database without a change of its own: each device empties its selection when it
 * receives the program's {@code DELETE}.
 */
@Component
@RequiredArgsConstructor
class ProgramSyncHandler implements SyncHandler {

    private final ProgramRepository programRepository;
    private final ProgramSelectionRepository selectionRepository;
    private final EntityManager entityManager;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return PROGRAM;
    }

    @Override
    public Set<SyncResourceType> resourceTypes() {
        return Set.of(PROGRAM, PROGRAM_SELECTION);
    }

    @Override
    public ParsedChange parse(PushChange pushChange) {
        boolean isSelection = pushChange.resourceType() == PROGRAM_SELECTION;
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                if (isSelection) {
                    return new ProgramSelectionChange.Creation(
                            pushChange, valuesReader.readAll(pushChange.values(), ProgramSelectionChange.Values.class));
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
                if (isSelection) {
                    return new ProgramSelectionChange.Update(
                            pushChange, valuesReader.readAll(pushChange.values(), ProgramSelectionChange.Values.class));
                }
                UpdateValues parsedValues = valuesReader.readAll(pushChange.values(), UpdateValues.class);
                return new Update(pushChange, new UpdateValues(
                        trimProgramName(parsedValues.name()), parsedValues.progressStartedAt()));
            }
            case DELETE -> {
                if (isSelection) {
                    // Selecting none is an update, so a selection is never deleted.
                    throw new InvalidRequestException(
                            "Unsupported change: " + pushChange.resourceType() + " " + pushChange.changeKind());
                }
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

    /**
     * Returns a conflict for each created ID that the user already has, and for each updated or deleted row whose base
     * version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        SyncResourceType type = changes.getFirst().pushChange().resourceType();
        List<UUID> ids = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, StoredRow> storedRows = findStoredRows(type, ids);

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            StoredRow stored = storedRows.get(pushChange.resourceId());
            if (stored == null) {
                if (pushChange.changeKind() == CREATE) {
                    continue;
                }
                throw new InvalidRequestException(
                        (type == PROGRAM ? "Program" : "Program selection") + " not found: " + pushChange.resourceId());
            }
            requireOwnedBy(user, stored.user(), type, stored.id());
            if (pushChange.changeKind() == CREATE || stored.version() != pushChange.baseVersion()) {
                conflicts.add(new ResourceVersion(type, stored.id(), stored.version()));
            }
        }
        return conflicts;
    }

    /** What {@link #findConflicts} needs of a stored program or selection. */
    private record StoredRow(UUID id, User user, int version) {}

    private Map<UUID, StoredRow> findStoredRows(SyncResourceType type, List<UUID> ids) {
        Stream<StoredRow> rows = type == PROGRAM
                ? programRepository.findAllById(ids).stream()
                        .map(program -> new StoredRow(program.getId(), program.getUser(), program.getVersion()))
                : selectionRepository.findAllById(ids).stream()
                        .map(selection -> new StoredRow(selection.getId(), selection.getUser(), selection.getVersion()));
        return rows.collect(Collectors.toMap(StoredRow::id, Function.identity()));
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
                // The database empties a selection of the program. Hibernate refuses to delete a program that a
                // loaded selection references, so the selection is detached and read again when it is next used.
                selectionRepository.findByUser(user).ifPresent(entityManager::detach);
                programRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            case ProgramSelectionChange.Creation creation -> {
                PushChange pushChange = creation.pushChange();
                UUID programId = creation.parsedValues().programId();
                if (storedParents.isDeleted(PROGRAM, programId, programRepository)) {
                    return Optional.empty();
                }

                ProgramSelection selection = selectionRepository.save(
                        new ProgramSelection(pushChange.resourceId(), user, findSelectedProgram(user, programId)));

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        selection.getVersion(),
                        valuesReader.toValues(creation.parsedValues())));
            }
            case ProgramSelectionChange.Update update -> {
                PushChange pushChange = update.pushChange();
                UUID programId = update.parsedValues().programId();
                if (storedParents.isDeleted(PROGRAM, programId, programRepository)) {
                    return Optional.empty();
                }

                ProgramSelection selection = selectionRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Program selection not found: " + pushChange.resourceId()));
                ProgramSelectionChange.Values storedValues = ProgramSelectionChange.Values.of(selection);
                selection.select(findSelectedProgram(user, programId));
                // The version is incremented at flush, and an unchanged selection leaves it as it was.
                selectionRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        selection.getVersion(),
                        valuesReader.toChangedValues(storedValues, update.parsedValues())));
            }
            default -> throw new IllegalArgumentException(
                    "Not a program change: " + change.pushChange().resourceType());
        }
    }

    /** Returns the program to select, including one created earlier in the same operation, or null for none. */
    private @Nullable Program findSelectedProgram(User user, @Nullable UUID programId) {
        if (programId == null) {
            return null;
        }
        Program program = programRepository.findById(programId)
                .orElseThrow(() -> new InvalidRequestException("Program not found: " + programId));
        requireOwnedBy(user, program.getUser(), PROGRAM, programId);
        return program;
    }

    @Override
    public List<ResourceKey> parentsOf(ParsedChange change) {
        UUID programId = switch (change) {
            case ProgramSelectionChange.Creation creation -> creation.parsedValues().programId();
            case ProgramSelectionChange.Update update -> update.parsedValues().programId();
            default -> null;
        };
        return programId == null ? List.of() : List.of(new ResourceKey(PROGRAM, programId));
    }

    @Override
    public Set<UUID> findStoredIds(Collection<UUID> ids) {
        return programRepository.findAllById(ids).stream().map(Program::getId).collect(Collectors.toSet());
    }

    @Override
    public List<UUID> findIds(User user) {
        return programRepository.findIds(user);
    }

    @Override
    public List<UUID> findIds(User user, SyncResourceType resourceType) {
        return resourceType == PROGRAM ? findIds(user) : selectionRepository.findIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // ID 는 이 사용자의 change log 에서 왔지만, 삭제된 ID 를 다른 사용자가 다시 만들었을 수 있어 소유자를 확인한다.
        return programRepository.findAllById(resourceIds).stream()
                .filter(program -> isSameUser(program.getUser(), user))
                .map(program -> PullResource.existing(
                        PROGRAM,
                        program.getId(),
                        program.getVersion(),
                        new ProgramState(program.getName(), program.getProgressStartedAt())))
                .toList();
    }

    @Override
    public List<PullResource> readStates(User user, SyncResourceType resourceType, List<UUID> resourceIds) {
        if (resourceType == PROGRAM) {
            return readStates(user, resourceIds);
        }
        return selectionRepository.findAllById(resourceIds).stream()
                .filter(selection -> isSameUser(selection.getUser(), user))
                .map(selection -> PullResource.existing(PROGRAM_SELECTION, selection.getId(), selection.getVersion(),
                        new ProgramSelectionState(ProgramSelectionChange.Values.of(selection).programId())))
                .toList();
    }

    private static void requireOwnedBy(User user, User owner, SyncResourceType type, UUID resourceId) {
        if (!isSameUser(owner, user)) {
            throw new InvalidRequestException("Resource belongs to another user: " + type + " " + resourceId);
        }
    }

    private static boolean isSameUser(User owner, User user) {
        return owner.getId().equals(user.getId());
    }
}
