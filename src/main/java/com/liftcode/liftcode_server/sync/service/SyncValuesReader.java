package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;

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
 * <p>
 * A create sends every field, so {@link #readAll} rejects a missing or null field.
 * An update sends only the fields that changed, so {@link #readPartial} leaves a missing field null
 * and rejects a field that is sent as null.
 */
@Component
public class SyncValuesReader {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JsonMapper allFieldsMapper;
    private final JsonMapper partialMapper;

    public SyncValuesReader(JsonMapper jsonMapper) {
        this.allFieldsMapper = jsonMapper.rebuild()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                .build();
        this.partialMapper = jsonMapper.rebuild()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .disable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                .build();
    }

    /** Reads values that must contain every field of the record, none of them null. */
    public <T> T readAll(Map<String, Object> values, Class<T> type) {
        requireValues(values);
        return convert(allFieldsMapper, values, type);
    }

    /**
     * Reads values that contain only some fields of the record. A missing field is null in the result.
     * Rejects empty values and a sent field that converts to null, which would otherwise look the same
     * as a missing field. A field converts to null when it is sent as null, and also when Jackson coerces
     * the sent value to null, such as an empty string for a timestamp.
     */
    public <T> T readPartial(Map<String, Object> values, Class<T> type) {
        requireValues(values);
        if (values.isEmpty()) {
            throw new InvalidRequestException("Field 'values' must not be empty");
        }

        T result = convert(partialMapper, values, type);

        Map<?, ?> converted = partialMapper.convertValue(result, Map.class);
        for (String field : values.keySet()) {
            if (converted.get(field) == null) {
                throw new InvalidRequestException("Missing or invalid value for field '%s'".formatted(field));
            }
        }
        return result;
    }

    /**
     * Converts parsed values into the values the change log records, with each field in the form it was
     * stored, such as a string for a number sent as a string field. Leaves out null fields, which
     * {@link #readPartial} uses for fields that were not sent.
     */
    public Map<String, Object> toValues(Object parsedValues) {
        Map<String, Object> values = new LinkedHashMap<>();
        partialMapper.convertValue(parsedValues, MAP_TYPE).forEach((field, value) -> {
            if (value != null) {
                values.put(field, value);
            }
        });
        return values;
    }

    private static void requireValues(Map<String, Object> values) {
        if (values == null) {
            throw new InvalidRequestException("Missing field 'values'");
        }
    }

    private static <T> T convert(JsonMapper mapper, Map<String, Object> values, Class<T> type) {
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
