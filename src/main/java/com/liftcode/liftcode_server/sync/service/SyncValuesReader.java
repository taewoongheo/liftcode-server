package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import jakarta.annotation.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Converts the values of a pushed change into a typed record, and that record back into the values
 * the change log records.
 * Rejects unknown keys and values of the wrong type with an {@link InvalidRequestException}.
 * Jackson coerces some values of another JSON type, such as the number 123 into the string "123",
 * so the change log records the converted record rather than the sent values.
 * A number with a fraction, such as -0.5, is rejected for an integer field: Jackson would otherwise cut it toward
 * zero, and a value the field's check rejects, such as a negative duration, would pass as 0.
 * <p>
 * A create and an update both send every field, so a missing field is an error and a null field means
 * the field is empty. An update records only the fields it changed, so a pull can tell which fields changed.
 */
@Component
public class SyncValuesReader {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JsonMapper mapper;

    public SyncValuesReader(JsonMapper jsonMapper) {
        this.mapper = jsonMapper.rebuild()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .disable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .build();
    }

    /**
     * Reads values that must contain every field of the record. A field may be null only when the record marks it
     * {@link Nullable}, such as a set's targets. A field converts to null when it is sent as null, and also when
     * Jackson coerces the sent value to null, such as an empty string for a timestamp.
     */
    public <T extends Record> T readAll(Map<String, Object> values, Class<T> type) {
        requireValues(values);
        T result = convert(values, type);
        for (RecordComponent component : type.getRecordComponents()) {
            boolean nullable = component.isAnnotationPresent(Nullable.class);
            if (!values.containsKey(component.getName()) || (valueOf(component, result) == null && !nullable)) {
                throw new InvalidRequestException("Missing or invalid value for field '%s'".formatted(component.getName()));
            }
        }
        return result;
    }

    private static Object valueOf(RecordComponent component, Record record) {
        try {
            return component.getAccessor().invoke(record);
        } catch (IllegalAccessException | InvocationTargetException e) {
            throw new IllegalStateException("Cannot read field '%s'".formatted(component.getName()), e);
        }
    }

    /**
     * Converts the values of a create into the values the change log records, with each field in the form it was
     * stored, such as a string for a number sent as a string field, and null fields kept.
     */
    public Map<String, Object> toValues(Record parsedValues) {
        return new LinkedHashMap<>(mapper.convertValue(parsedValues, MAP_TYPE));
    }

    /**
     * Returns the fields of an update whose value differs from the stored one, in the form {@link #toValues} gives.
     * A field the update empties is recorded as null. An update that changes nothing records no fields.
     *
     * @param storedValues the resource's values before the update, in the same record type as the update
     */
    public <T extends Record> Map<String, Object> toChangedValues(T storedValues, T parsedValues) {
        Map<String, Object> stored = toValues(storedValues);
        Map<String, Object> changed = new LinkedHashMap<>();
        toValues(parsedValues).forEach((field, value) -> {
            if (!Objects.equals(stored.get(field), value)) {
                changed.put(field, value);
            }
        });
        return changed;
    }

    private static void requireValues(Map<String, Object> values) {
        if (values == null) {
            throw new InvalidRequestException("Missing field 'values'");
        }
    }

    private <T> T convert(Map<String, Object> values, Class<T> type) {
        try {
            return mapper.convertValue(values, type);
        } catch (JacksonException e) {
            String field = fieldPath(e);
            String message = e instanceof UnrecognizedPropertyException
                    ? "Unknown field '%s'".formatted(field)
                    : "Missing or invalid value for field '%s'".formatted(field);
            throw new InvalidRequestException(message, e);
        }
    }

    private static String fieldPath(JacksonException e) {
        return e.getPath().stream()
                .map(JacksonException.Reference::getPropertyName)
                .filter(Objects::nonNull)
                .collect(Collectors.joining("."));
    }
}
