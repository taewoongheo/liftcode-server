package com.liftcode.liftcode_server.program.service;

import com.liftcode.liftcode_server.common.util.FractionalIndex;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.program.domain.ProgramItem;
import com.liftcode.liftcode_server.program.dto.ProgramItemState;
import com.liftcode.liftcode_server.program.repository.ProgramItemRepository;
import com.liftcode.liftcode_server.program.repository.ProgramRepository;
import com.liftcode.liftcode_server.program.service.ProgramItemChange.Creation;
import com.liftcode.liftcode_server.program.service.ProgramItemChange.CreationValues;
import com.liftcode.liftcode_server.program.service.ProgramItemChange.Deletion;
import com.liftcode.liftcode_server.program.service.ProgramItemChange.Update;
import com.liftcode.liftcode_server.program.service.ProgramItemChange.UpdateValues;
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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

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
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;

/**
 * Handles {@code PROGRAM_ITEM} for sync.
 * <p>
 * An item's program may be created in the same operation, so the handler checks the program when it applies
 * the item, not in {@link #findConflicts}. {@link SyncService} applies programs before their items, so the
 * program is saved by then. A missing program fails the whole push with 400, which rolls back every change.
 * A sort key that another item holds, or more than {@link Program#MAX_ITEMS} items in a program, is a conflict, found
 * by {@link ProgramSyncRules} before anything is applied.
 * <p>
 * Deleting a program deletes its items in the database without a {@code DELETE} for each item
 * (see {@code SyncService#readResources}). A client deletes an item on its own only when it removes one item.
 * {@link SyncService} calls it inside its transaction.
 */
@Component
@RequiredArgsConstructor
class ProgramItemSyncHandler implements SyncHandler {

    private final ProgramItemRepository programItemRepository;
    private final ProgramRepository programRepository;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return PROGRAM_ITEM;
    }

    @Override
    public ProgramItemChange parse(PushChange pushChange) {
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                CreationValues parsedValues = valuesReader.readAll(pushChange.values(), CreationValues.class);
                requireCanonicalSortKey(parsedValues.sortKey());
                return new Creation(pushChange, parsedValues);
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                UpdateValues parsedValues = valuesReader.readAll(pushChange.values(), UpdateValues.class);
                requireCanonicalSortKey(parsedValues.sortKey());
                return new Update(pushChange, parsedValues);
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

    private static void requireCanonicalSortKey(String sortKey) {
        if (!FractionalIndex.isCanonical(sortKey)) {
            throw new InvalidRequestException("Field 'sortKey' must be a canonical fractional index");
        }
    }

    /**
     * Returns a conflict for each created item ID that the user already has, as program creates do,
     * and for each updated or deleted item whose base version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<ResourceVersion> conflicts = new ArrayList<>();

        List<UUID> itemIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();

        Map<UUID, ProgramItem> existingItems = programItemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(ProgramItem::getId, Function.identity()));

        // create
        List<UUID> createdItemIds = changes.stream()
                .filter(change -> change.pushChange().changeKind() == CREATE)
                .map(change -> change.pushChange().resourceId())
                .toList();

        for (UUID itemId : createdItemIds) {
            ProgramItem existing = existingItems.get(itemId);
            if (existing == null) {
                continue;
            }
            requireOwnedBy(existing, user);
            conflicts.add(new ResourceVersion(PROGRAM_ITEM, itemId, existing.getVersion()));
        }

        // update, delete
        List<PushChange> changesToExisting = changes.stream()
                .map(ParsedChange::pushChange)
                .filter(pushChange -> pushChange.changeKind() == UPDATE || pushChange.changeKind() == DELETE)
                .toList();

        for (PushChange pushChange : changesToExisting) {
            UUID itemId = pushChange.resourceId();
            ProgramItem existing = existingItems.get(itemId);
            if (existing == null) {
                throw new InvalidRequestException("Program item not found: " + itemId);
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(PROGRAM_ITEM, itemId, existing.getVersion()));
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
                if (storedParents.isDeleted(PROGRAM, parsedValues.programId(), programRepository)) {
                    return Optional.empty();
                }

                Program program = findOwnedProgram(user, parsedValues.programId());

                ProgramItem item = programItemRepository.save(
                        new ProgramItem(pushChange.resourceId(), program, parsedValues.sortKey()));

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        item.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                if (!programItemRepository.existsById(pushChange.resourceId())) {
                    // findConflicts found it stored, so a parent deleted earlier in this operation took it.
                    return Optional.empty();
                }
                UpdateValues parsedValues = update.parsedValues();

                ProgramItem item = programItemRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Program item not found: " + pushChange.resourceId()));

                UpdateValues storedValues = UpdateValues.of(item);
                item.changeSortKey(parsedValues.sortKey());
                // The version is incremented at flush, and an unchanged key leaves it as it was.
                programItemRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        item.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues)));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                if (!programItemRepository.existsById(pushChange.resourceId())) {
                    // findConflicts found it stored, so a parent deleted earlier in this operation took it.
                    return Optional.empty();
                }
                programItemRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            default -> throw new IllegalArgumentException(
                    "Not a program item change: " + change.pushChange().resourceType());
        }
    }

    /** Returns the user's program, including one created earlier in the same operation. */
    private Program findOwnedProgram(User user, UUID programId) {
        Program program = programRepository.findById(programId)
                .orElseThrow(() -> new InvalidRequestException("Program not found: " + programId));
        if (!program.getUser().getId().equals(user.getId())) {
            throw new InvalidRequestException("Resource belongs to another user: " + PROGRAM + " " + programId);
        }
        return program;
    }

    @Override
    public List<ResourceKey> parentsOf(ParsedChange change) {
        return change instanceof Creation creation
                ? List.of(new ResourceKey(PROGRAM, creation.parsedValues().programId()))
                : List.of();
    }


    @Override
    public Set<UUID> findStoredIds(Collection<UUID> ids) {
        return programItemRepository.findAllById(ids).stream().map(ProgramItem::getId).collect(Collectors.toSet());
    }

    @Override
    public List<UUID> findIds(User user) {
        return programItemRepository.findIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // ID 는 이 사용자의 change log 에서 왔지만, 삭제된 ID 를 다른 사용자가 다시 만들었을 수 있어 소유자를 확인한다.
        return programItemRepository.findAllById(resourceIds).stream()
                .filter(item -> isOwnedBy(item, user))
                .map(item -> PullResource.existing(
                        PROGRAM_ITEM,
                        item.getId(),
                        item.getVersion(),
                        new ProgramItemState(item.getProgram().getId(), item.getSortKey())))
                .toList();
    }

    private static void requireOwnedBy(ProgramItem item, User user) {
        if (!isOwnedBy(item, user)) {
            throw new InvalidRequestException("Resource belongs to another user: " + PROGRAM_ITEM + " " + item.getId());
        }
    }

    private static boolean isOwnedBy(ProgramItem item, User user) {
        return item.getProgram().getUser().getId().equals(user.getId());
    }
}
