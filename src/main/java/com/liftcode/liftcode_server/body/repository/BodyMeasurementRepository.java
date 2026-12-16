package com.liftcode.liftcode_server.body.repository;

import com.liftcode.liftcode_server.body.domain.BodyMeasurement;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface BodyMeasurementRepository extends JpaRepository<BodyMeasurement, UUID> {

    @Query("select b.id from BodyMeasurement b where b.user = :user")
    List<UUID> findIds(User user);
}
