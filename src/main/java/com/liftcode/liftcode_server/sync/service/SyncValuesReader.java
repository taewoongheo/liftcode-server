package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Converts the values of a pushed change into a typed record.
 * Rejects unknown keys and values of the wrong type with an {@link InvalidRequestException}.
 */
@Component
public class SyncValuesReader {

    private final JsonMapper mapper;

    public SyncValuesReader(JsonMapper jsonMapper) {
        this.mapper = jsonMapper.rebuild()
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .disable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
                .build();
    }

    public <T> T read(Map<String, Object> values, Class<T> type) {
        if (values == null) {
            throw new InvalidRequestException("Missing field 'values'");
        }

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
