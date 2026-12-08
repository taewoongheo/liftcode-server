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
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;

/**
 * Handles {@code PROGRAM_ITEM} for sync. Only creates are supported so far.
 * <p>
 * An item's program may be created in the same operation, so the handler checks the program when it applies
 * the item, not in {@link #findConflicts}. {@link SyncService} applies programs before their items, so the
 * program is saved by then. A missing program fails the whole push with 400, which rolls back every change.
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
        if (pushChange.changeKind() != CREATE) {
            throw new InvalidRequestException(
                    "Unsupported change: " + pushChange.resourceType() + " " + pushChange.changeKind());
        }
        if (pushChange.baseVersion() != null) {
            throw new InvalidRequestException(
                    "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
        }
        CreationValues parsedValues = valuesReader.readAll(pushChange.values(), CreationValues.class);
        if (!FractionalIndex.isCanonical(parsedValues.sortKey())) {
            throw new InvalidRequestException("Field 'sortKey' must be a canonical fractional index");
        }
        return new Creation(pushChange, parsedValues);
    }

    /** Returns a conflict for each item ID that the user already has, as program creates do. */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> itemIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();

        Map<UUID, ProgramItem> existingItems = programItemRepository.findAllById(itemIds).stream()
                .collect(Collectors.toMap(ProgramItem::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (UUID itemId : itemIds) {
            ProgramItem existing = existingItems.get(itemId);
            if (existing == null) {
                continue;
            }
            if (!isOwnedBy(existing, user)) {
                throw new InvalidRequestException("Resource belongs to another user: " + PROGRAM_ITEM + " " + itemId);
            }
            conflicts.add(new ResourceVersion(PROGRAM_ITEM, itemId, existing.getVersion()));
        }
        return conflicts;
    }

    @Override
    public SyncChange apply(User user, ParsedChange change) {
        if (!(change instanceof Creation creation)) {
            throw new IllegalArgumentException("Not a program item change: " + change.pushChange().resourceType());
        }
        PushChange pushChange = creation.pushChange();
        CreationValues parsedValues = creation.parsedValues();

        Program program = findOwnedProgram(user, parsedValues.programId());

        // FlushMode.AUTO
        if (programItemRepository.existsByProgramAndSortKey(program, parsedValues.sortKey())) {
            throw new InvalidRequestException(
                    "Sort key already used in program " + program.getId() + ": " + parsedValues.sortKey());
        }

        ProgramItem item = programItemRepository.save(
                new ProgramItem(pushChange.resourceId(), program, parsedValues.sortKey(), null));

        return new SyncChange(
                pushChange.resourceType(),
                pushChange.resourceId(),
                pushChange.changeKind(),
                item.getVersion(),
                pushChange.values());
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

    private static boolean isOwnedBy(ProgramItem item, User user) {
        return item.getProgram().getUser().getId().equals(user.getId());
    }
}
