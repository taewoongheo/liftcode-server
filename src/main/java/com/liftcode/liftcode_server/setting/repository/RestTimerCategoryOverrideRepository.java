package com.liftcode.liftcode_server.setting.repository;

import com.liftcode.liftcode_server.setting.domain.RestTimerCategory;
import com.liftcode.liftcode_server.setting.domain.RestTimerCategoryOverride;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface RestTimerCategoryOverrideRepository extends JpaRepository<RestTimerCategoryOverride, UUID> {

    List<RestTimerCategoryOverride> findAllByUserAndCategoryIn(User user, Collection<RestTimerCategory> categories);
}
