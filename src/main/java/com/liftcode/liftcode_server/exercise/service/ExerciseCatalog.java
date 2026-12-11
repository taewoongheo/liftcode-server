package com.liftcode.liftcode_server.exercise.service;

import com.liftcode.liftcode_server.exercise.domain.TrackingType;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The exercises the app offers, with what each one measures. It is a copy of the app's catalog in
 * {@code exercise-catalog.json}, so the server can check that a set fits its exercise.
 * <p>
 * An exercise the file does not list is rejected. When the app adds an exercise, add it here and deploy the server
 * before the app is released.
 */
@Component
public class ExerciseCatalog {

    private static final String CATALOG_FILE = "exercise-catalog.json";

    /** The app lets a plan leave the reps of these exercises empty. It allows it only in one training mode, which the server does not store. */
    private static final Set<String> REPS_TARGET_OPTIONAL = Set.of("squat_bodyweight");

    private final Map<String, TrackingType> trackingTypes;

    public ExerciseCatalog(JsonMapper jsonMapper) {
        try (InputStream catalog = new ClassPathResource(CATALOG_FILE).getInputStream()) {
            this.trackingTypes = Map.copyOf(jsonMapper.readValue(catalog, new TypeReference<Map<String, TrackingType>>() {}));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + CATALOG_FILE, e);
        }
    }

    /** Returns what the exercise measures, or empty when the catalog does not have the exercise. */
    public Optional<TrackingType> findTrackingType(String exerciseKey) {
        return Optional.ofNullable(trackingTypes.get(exerciseKey));
    }

    public boolean isRepsTargetOptional(String exerciseKey) {
        return REPS_TARGET_OPTIONAL.contains(exerciseKey);
    }
}
