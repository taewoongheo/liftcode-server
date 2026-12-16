package com.liftcode.liftcode_server.log.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.log.domain.RestLog;
import com.liftcode.liftcode_server.log.domain.TrainingLog;
import com.liftcode.liftcode_server.log.domain.TrainingLog.ProgramSnapshot;
import com.liftcode.liftcode_server.log.dto.RestLogState;
import com.liftcode.liftcode_server.log.repository.TrainingLogRepository;
import com.liftcode.liftcode_server.log.service.RestLogChange.Creation;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.StoredParents;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.REST_LOG;

/**
 * Handles {@code REST_LOG} for sync. A log is created once, when the user completes a rest day of a program, and is
 * never changed or deleted, so the handler takes only creates, as {@link WorkoutLogSyncHandler} does. A program
 * repeats, so the same rest day can have many logs.
 * <p>
 * A log has no version, since nothing changes it. Sync still reports one, which is always {@value #VERSION}.
 */
@Component
@RequiredArgsConstructor
class RestLogSyncHandler implements SyncHandler {

    /** The version sync reports for every log. */
    static final int VERSION = 0;

    private final TrainingLogRepository trainingLogRepository;
    private final SyncValuesReader valuesReader;
    private final EntityManager entityManager;

    @Override
    public SyncResourceType resourceType() {
        return REST_LOG;
    }

    @Override
    public RestLogChange parse(PushChange pushChange) {
        if (pushChange.changeKind() != CREATE) {
            throw new InvalidRequestException(
                    "Unsupported change: " + pushChange.resourceType() + " " + pushChange.changeKind());
        }
        if (pushChange.baseVersion() != null) {
            throw new InvalidRequestException(
                    "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
        }
        RestLogState values = valuesReader.readAll(pushChange.values(), RestLogState.class);
        String programName = LogValueChecks.checkProgramSnapshot(values.programNameSnapshot(), values.itemPositionSnapshot());
        return new Creation(pushChange, new RestLogState(values.completedAt(), values.programId(),
                values.programItemId(), programName, values.itemPositionSnapshot()));
    }

    /** Returns a conflict for each log that is already stored. Rejects the ID of a workout log. */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> logIds = changes.stream().map(change -> change.pushChange().resourceId()).toList();

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (TrainingLog stored : trainingLogRepository.findAllById(logIds)) {
            if (!stored.getUser().getId().equals(user.getId())) {
                throw new InvalidRequestException("Resource belongs to another user: " + REST_LOG + " " + stored.getId());
            }
            if (!(stored instanceof RestLog)) {
                throw new InvalidRequestException("The ID is already used by a workout log: " + stored.getId());
            }
            conflicts.add(new ResourceVersion(REST_LOG, stored.getId(), VERSION));
        }
        return conflicts;
    }

    @Override
    public Optional<SyncChange> apply(User user, ParsedChange change, StoredParents storedParents) {
        if (!(change instanceof Creation creation)) {
            throw new IllegalArgumentException("Not a rest log change: " + change.pushChange().resourceType());
        }
        PushChange pushChange = creation.pushChange();
        RestLogState values = creation.parsedValues();

        // persist, not save: an entity with an assigned ID and no version looks stored to save, which would merge it.
        entityManager.persist(new RestLog(pushChange.resourceId(), user, values.completedAt(), new ProgramSnapshot(
                values.programId(), values.programItemId(), values.programNameSnapshot(), values.itemPositionSnapshot())));

        return Optional.of(new SyncChange(
                pushChange.resourceType(),
                pushChange.resourceId(),
                pushChange.changeKind(),
                VERSION,
                valuesReader.toValues(values)));
    }

    @Override
    public List<UUID> findIds(User user) {
        return trainingLogRepository.findRestLogIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created the same random ID.
        return trainingLogRepository.findRestLogs(user, resourceIds).stream()
                .map(log -> PullResource.existing(REST_LOG, log.getId(), VERSION, RestLogState.of(log)))
                .toList();
    }
}
