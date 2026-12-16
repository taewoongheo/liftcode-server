package com.liftcode.liftcode_server.body.service;

import com.liftcode.liftcode_server.body.domain.BodyMeasurement;
import com.liftcode.liftcode_server.body.dto.BodyMeasurementState;
import com.liftcode.liftcode_server.body.repository.BodyMeasurementRepository;
import com.liftcode.liftcode_server.body.service.BodyMeasurementChange.Creation;
import com.liftcode.liftcode_server.body.service.BodyMeasurementChange.Deletion;
import com.liftcode.liftcode_server.body.service.BodyMeasurementChange.Update;
import com.liftcode.liftcode_server.body.service.BodyMeasurementChange.Values;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.BODY_MEASUREMENT;

/**
 * Handles {@code BODY_MEASUREMENT} for sync. A user has any number of measurements, several a day too. Each has at
 * least one value, within the app's ranges ({@code body-measurements/measurement.ts}), which the database checks too.
 * The client's {@code createdAt} and {@code updatedAt} are not sent: the server keeps its own audit timestamps.
 */
@Component
@RequiredArgsConstructor
class BodyMeasurementSyncHandler implements SyncHandler {

    private final BodyMeasurementRepository measurementRepository;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return BODY_MEASUREMENT;
    }

    @Override
    public BodyMeasurementChange parse(PushChange pushChange) {
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                return new Creation(pushChange, readValues(pushChange));
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                return new Update(pushChange, readValues(pushChange));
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

    /** Applies the database checks before any write, so an invalid measurement returns 400 instead of failing on them. */
    private Values readValues(PushChange pushChange) {
        Values values = valuesReader.readAll(pushChange.values(), Values.class);
        if (values.weightKg() == null && values.bodyFatPercentage() == null && values.skeletalMuscleMassKg() == null) {
            throw new InvalidRequestException(
                    "At least one of 'weightKg', 'bodyFatPercentage' and 'skeletalMuscleMassKg' must be set");
        }
        if (values.weightKg() != null && !(values.weightKg() > 0 && values.weightKg() <= 1000)) {
            throw new InvalidRequestException("Field 'weightKg' must be greater than 0 and at most 1000");
        }
        if (values.bodyFatPercentage() != null
                && !(values.bodyFatPercentage() >= 0 && values.bodyFatPercentage() <= 100)) {
            throw new InvalidRequestException("Field 'bodyFatPercentage' must be 0 to 100");
        }
        if (values.skeletalMuscleMassKg() != null
                && !(values.skeletalMuscleMassKg() > 0 && values.skeletalMuscleMassKg() <= 1000)) {
            throw new InvalidRequestException("Field 'skeletalMuscleMassKg' must be greater than 0 and at most 1000");
        }
        return values;
    }

    /**
     * Returns a conflict for each created measurement ID that the user already has, and for each updated or deleted
     * measurement whose base version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> measurementIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, BodyMeasurement> existingMeasurements = measurementRepository.findAllById(measurementIds).stream()
                .collect(Collectors.toMap(BodyMeasurement::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            BodyMeasurement existing = existingMeasurements.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(BODY_MEASUREMENT, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Body measurement not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(BODY_MEASUREMENT, existing.getId(), existing.getVersion()));
            }
        }
        return conflicts;
    }

    @Override
    public Optional<SyncChange> apply(User user, ParsedChange change, StoredParents storedParents) {
        switch (change) {
            case Creation creation -> {
                PushChange pushChange = creation.pushChange();
                Values parsedValues = creation.parsedValues();

                BodyMeasurement measurement = measurementRepository.save(new BodyMeasurement(pushChange.resourceId(),
                        user, parsedValues.measuredAt(), parsedValues.measuredOn(), parsedValues.weightKg(),
                        parsedValues.bodyFatPercentage(), parsedValues.skeletalMuscleMassKg()));

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        measurement.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                Values parsedValues = update.parsedValues();

                BodyMeasurement measurement = measurementRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException("Body measurement not found: " + pushChange.resourceId()));
                Values storedValues = Values.of(measurement);
                measurement.change(parsedValues.measuredAt(), parsedValues.measuredOn(), parsedValues.weightKg(),
                        parsedValues.bodyFatPercentage(), parsedValues.skeletalMuscleMassKg());
                // The version is incremented at flush, and an unchanged measurement leaves it as it was.
                measurementRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        measurement.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues)));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                measurementRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            default -> throw new IllegalArgumentException(
                    "Not a body measurement change: " + change.pushChange().resourceType());
        }
    }

    @Override
    public List<UUID> findIds(User user) {
        return measurementRepository.findIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created a deleted ID again.
        return measurementRepository.findAllById(resourceIds).stream()
                .filter(measurement -> isOwnedBy(measurement, user))
                .map(measurement -> PullResource.existing(BODY_MEASUREMENT, measurement.getId(), measurement.getVersion(),
                        new BodyMeasurementState(measurement.getMeasuredAt(), measurement.getMeasuredOn(),
                                measurement.getWeightKg(), measurement.getBodyFatPercentage(),
                                measurement.getSkeletalMuscleMassKg())))
                .toList();
    }

    private static void requireOwnedBy(BodyMeasurement measurement, User user) {
        if (!isOwnedBy(measurement, user)) {
            throw new InvalidRequestException("Resource belongs to another user: " + BODY_MEASUREMENT + " " + measurement.getId());
        }
    }

    private static boolean isOwnedBy(BodyMeasurement measurement, User user) {
        return measurement.getUser().getId().equals(user.getId());
    }
}
