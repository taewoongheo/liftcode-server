package com.liftcode.liftcode_server.gym.service;

import com.liftcode.liftcode_server.gym.domain.WeightMethod;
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
 * The equipment the app offers, with the weight methods each one supports. It is a copy of the app's catalog in
 * {@code equipment-catalog.json}, so the server can check a gym's equipment and its weight settings.
 * <p>
 * Equipment the file does not list is rejected. When the app adds equipment, add it here and deploy the server
 * before the app is released.
 */
@Component
public class EquipmentCatalog {

    private static final String CATALOG_FILE = "equipment-catalog.json";

    private final Map<String, Set<WeightMethod>> weightMethods;

    public EquipmentCatalog(JsonMapper jsonMapper) {
        try (InputStream catalog = new ClassPathResource(CATALOG_FILE).getInputStream()) {
            Map<String, Set<WeightMethod>> read =
                    jsonMapper.readValue(catalog, new TypeReference<Map<String, Set<WeightMethod>>>() {});
            this.weightMethods = Map.copyOf(read);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + CATALOG_FILE, e);
        }
    }

    /**
     * Returns the weight methods the equipment supports, empty for equipment without weight settings,
     * or empty optional when the catalog does not have the equipment.
     */
    public Optional<Set<WeightMethod>> findWeightMethods(String equipmentId) {
        return Optional.ofNullable(weightMethods.get(equipmentId)).map(Set::copyOf);
    }
}
