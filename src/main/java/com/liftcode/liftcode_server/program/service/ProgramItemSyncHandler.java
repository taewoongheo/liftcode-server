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
import com.liftcode.liftcode_server.sync.service.RuleConflicts;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
 * in {@link #findConflicts} before anything is applied.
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

        if (!conflicts.isEmpty()) {
            return conflicts;
        }
        return findBrokenRules(user, changes, existingItems);
    }

    /**
     * Checks the rules each program keeps, over the stored items of the programs the changes touch. Two devices can
     * break a rule together by changing different items, so a broken rule is a conflict on the other device's items.
     */
    private List<ResourceVersion> findBrokenRules(User user, List<ParsedChange> changes,
                                                  Map<UUID, ProgramItem> existingItems) {
        Set<UUID> programIds = changes.stream().map(change -> programIdOf(change, existingItems)).collect(Collectors.toSet());
        List<ProgramItem> storedItems = programItemRepository.findAllInPrograms(user, programIds);

        List<ResourceVersion> takenSortKeys = findTakenSortKeys(changes, storedItems, existingItems);
        if (!takenSortKeys.isEmpty()) {
            return takenSortKeys;
        }

        RuleConflicts conflicts = new RuleConflicts(PROGRAM_ITEM, changes,
                storedItems.stream().collect(Collectors.toMap(ProgramItem::getId, ProgramItem::getVersion)));
        itemIdsAfter(changes, storedItems, existingItems).forEach(
                (programId, itemIds) -> checkItemLimit(conflicts, programId, itemIds));
        return conflicts.toList();
    }

    /**
     * Returns the stored items in the same program whose {@code sortKey} a change in the operation also uses.
     * <p>
     * Two devices that add an item at the same position while offline can pick the same {@code sortKey}. The item
     * that reached the server first keeps it, and the later change is a conflict on that item.
     * <p>
     * Items that the operation itself changes are not compared. A client picks a new {@code sortKey} between the
     * keys it already knows, so it never picks the key of an item it changes.
     */
    private static List<ResourceVersion> findTakenSortKeys(List<ParsedChange> changes, List<ProgramItem> storedItems,
                                                           Map<UUID, ProgramItem> existingItems) {
        Set<UUID> changedIds = changes.stream().map(change -> change.pushChange().resourceId()).collect(Collectors.toSet());
        List<ProgramItem> otherItems = storedItems.stream()
                .filter(item -> !changedIds.contains(item.getId()))
                .toList();

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            String sortKey = switch (change) {
                case Creation creation -> creation.parsedValues().sortKey();
                case Update update -> update.parsedValues().sortKey();
                default -> null;
            };
            if (sortKey == null) {
                continue;
            }
            UUID programId = programIdOf(change, existingItems);
            otherItems.stream()
                    .filter(item -> item.getProgram().getId().equals(programId) && item.getSortKey().equals(sortKey))
                    .forEach(item -> conflicts.add(new ResourceVersion(PROGRAM_ITEM, item.getId(), item.getVersion())));
        }
        return conflicts;
    }

    /** Two devices that each add days offline can together pass the limit that each of them keeps. */
    private static void checkItemLimit(RuleConflicts conflicts, UUID programId, Set<UUID> itemIds) {
        if (itemIds.size() > Program.MAX_ITEMS) {
            conflicts.add("Program " + programId + " has more than " + Program.MAX_ITEMS + " items", itemIds);
        }
    }

    /** Returns the item IDs of each program the changes touch, as the operation would leave them. */
    private static Map<UUID, Set<UUID>> itemIdsAfter(List<ParsedChange> changes, List<ProgramItem> storedItems,
                                                     Map<UUID, ProgramItem> existingItems) {
        Map<UUID, Set<UUID>> itemIdsByProgram = new LinkedHashMap<>();
        for (ProgramItem item : storedItems) {
            itemIdsByProgram.computeIfAbsent(item.getProgram().getId(), id -> new LinkedHashSet<>()).add(item.getId());
        }
        for (ParsedChange change : changes) {
            Set<UUID> itemIds = itemIdsByProgram.computeIfAbsent(
                    programIdOf(change, existingItems), id -> new LinkedHashSet<>());
            switch (change) {
                case Creation creation -> itemIds.add(creation.pushChange().resourceId());
                case Deletion deletion -> itemIds.remove(deletion.pushChange().resourceId());
                default -> {
                }
            }
        }
        return itemIdsByProgram;
    }

    /** A created item names its program. An updated or deleted one is stored, so its program is known. */
    private static UUID programIdOf(ParsedChange change, Map<UUID, ProgramItem> existingItems) {
        return change instanceof Creation creation
                ? creation.parsedValues().programId()
                : existingItems.get(change.pushChange().resourceId()).getProgram().getId();
    }

    @Override
    public SyncChange apply(User user, ParsedChange change) {
        switch (change) {
            case Creation creation -> {
                PushChange pushChange = creation.pushChange();
                CreationValues parsedValues = creation.parsedValues();

                Program program = findOwnedProgram(user, parsedValues.programId());

                ProgramItem item = programItemRepository.save(
                        new ProgramItem(pushChange.resourceId(), program, parsedValues.sortKey()));

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        item.getVersion(),
                        valuesReader.toValues(parsedValues));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                UpdateValues parsedValues = update.parsedValues();

                ProgramItem item = programItemRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Program item not found: " + pushChange.resourceId()));

                UpdateValues storedValues = UpdateValues.of(item);
                item.changeSortKey(parsedValues.sortKey());
                // The version is incremented at flush, and an unchanged key leaves it as it was.
                programItemRepository.flush();

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        item.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                programItemRepository.deleteById(pushChange.resourceId());

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null);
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
