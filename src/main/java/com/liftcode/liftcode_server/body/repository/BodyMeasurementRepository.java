package com.liftcode.liftcode_server.body.repository;

import com.liftcode.liftcode_server.body.domain.BodyMeasurement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface BodyMeasurementRepository extends JpaRepository<BodyMeasurement, UUID> {
}
