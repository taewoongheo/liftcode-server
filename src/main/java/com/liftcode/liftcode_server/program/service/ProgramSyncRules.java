package com.liftcode.liftcode_server.program.service;

import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.program.domain.ProgramItem;
import com.liftcode.liftcode_server.program.repository.ProgramItemRepository;
import com.liftcode.liftcode_server.program.repository.ProgramSelectionRepository;
import com.liftcode.liftcode_server.program.service.ProgramItemChange.Creation;
import com.liftcode.liftcode_server.program.service.ProgramItemChange.Deletion;
import com.liftcode.liftcode_server.program.service.ProgramItemChange.Update;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.RuleConflicts;
import com.liftcode.liftcode_server.sync.service.SyncRules;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.sync.service.UniqueKeyConflicts;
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

import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_SELECTION;

/**
 * Checks the rules of each program's items on the state an operation would leave, for {@link SyncService}: distinct
 * sort keys, and at most {@link Program#MAX_ITEMS} items. Two devices can each keep these rules and break them
 * together by changing different items, so a broken rule is a conflict on the other device's items.
 * <p>
 * Also checks that a user has at most one program selection (see {@link UniqueKeyConflicts}).
 */
@Component
@RequiredArgsConstructor
class ProgramSyncRules implements SyncRules {

    private final ProgramItemRepository programItemRepository;
    private final ProgramSelectionRepository selectionRepository;

    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<ResourceVersion> conflicts = new ArrayList<>(findItemConflicts(user, changes));
        conflicts.addAll(findSelectionConflicts(user, changes));
        return conflicts;
    }

    private List<ResourceVersion> findSelectionConflicts(User user, List<ParsedChange> changes) {
        RuleConflicts ruleConflicts = new RuleConflicts(changes);
        UniqueKeyConflicts<UUID> selections = new UniqueKeyConflicts<>(PROGRAM_SELECTION, changes, ruleConflicts);
        for (ParsedChange change : changes) {
            if (change instanceof ProgramSelectionChange.Creation creation) {
                selections.addCreated(user.getId(), creation.pushChange().resourceId());
            }
        }
        if (selections.hasCreated()) {
            selectionRepository.findByUser(user)
                    .ifPresent(stored -> selections.addStored(user.getId(), stored.getId(), stored.getVersion()));
        }
        selections.addConflicts(key -> "User has more than one program selection");
        return ruleConflicts.toList();
    }

    private List<ResourceVersion> findItemConflicts(User user, List<ParsedChange> changes) {
        List<ProgramItemChange> itemChanges = changes.stream()
                .filter(ProgramItemChange.class::isInstance)
                .map(ProgramItemChange.class::cast)
                .toList();
        if (itemChanges.isEmpty()) {
            return List.of();
        }

        List<UUID> storedIds = itemChanges.stream()
                .filter(change -> !(change instanceof Creation))
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, ProgramItem> existingItems = programItemRepository.findAllById(storedIds).stream()
                .collect(Collectors.toMap(ProgramItem::getId, Function.identity()));

        Set<UUID> programIds = itemChanges.stream()
                .map(change -> programIdOf(change, existingItems))
                .collect(Collectors.toSet());
        List<ProgramItem> storedItems = programItemRepository.findAllInPrograms(user, programIds);

        List<ResourceVersion> takenSortKeys = findTakenSortKeys(itemChanges, storedItems, existingItems);
        if (!takenSortKeys.isEmpty()) {
            return takenSortKeys;
        }

        RuleConflicts conflicts = new RuleConflicts(changes);
        storedItems.forEach(item -> conflicts.addStored(PROGRAM_ITEM, item.getId(), item.getVersion()));
        itemIdsAfter(itemChanges, storedItems, existingItems).forEach(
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
    private static List<ResourceVersion> findTakenSortKeys(List<ProgramItemChange> changes,
                                                           List<ProgramItem> storedItems,
                                                           Map<UUID, ProgramItem> existingItems) {
        Set<UUID> changedIds = changes.stream().map(change -> change.pushChange().resourceId()).collect(Collectors.toSet());
        List<ProgramItem> otherItems = storedItems.stream()
                .filter(item -> !changedIds.contains(item.getId()))
                .toList();

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ProgramItemChange change : changes) {
            String sortKey = switch (change) {
                case Creation creation -> creation.parsedValues().sortKey();
                case Update update -> update.parsedValues().sortKey();
                case Deletion deletion -> null;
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
            conflicts.add("Program " + programId + " has more than " + Program.MAX_ITEMS + " items",
                    PROGRAM_ITEM, itemIds);
        }
    }

    /** Returns the item IDs of each program the changes touch, as the operation would leave them. */
    private static Map<UUID, Set<UUID>> itemIdsAfter(List<ProgramItemChange> changes, List<ProgramItem> storedItems,
                                                     Map<UUID, ProgramItem> existingItems) {
        Map<UUID, Set<UUID>> itemIdsByProgram = new LinkedHashMap<>();
        for (ProgramItem item : storedItems) {
            itemIdsByProgram.computeIfAbsent(item.getProgram().getId(), id -> new LinkedHashSet<>()).add(item.getId());
        }
        for (ProgramItemChange change : changes) {
            Set<UUID> itemIds = itemIdsByProgram.computeIfAbsent(
                    programIdOf(change, existingItems), id -> new LinkedHashSet<>());
            switch (change) {
                case Creation creation -> itemIds.add(creation.pushChange().resourceId());
                case Deletion deletion -> itemIds.remove(deletion.pushChange().resourceId());
                case Update update -> {
                }
            }
        }
        return itemIdsByProgram;
    }

    /** A created item names its program. An updated or deleted one is stored, so its program is known. */
    private static UUID programIdOf(ProgramItemChange change, Map<UUID, ProgramItem> existingItems) {
        return change instanceof Creation creation
                ? creation.parsedValues().programId()
                : existingItems.get(change.pushChange().resourceId()).getProgram().getId();
    }
}
