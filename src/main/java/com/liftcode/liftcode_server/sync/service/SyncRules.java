package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.user.domain.User;

import java.util.List;

/**
 * Checks the rules that span several resources, such as the exercises and sets of one workout, on the state an
 * operation would leave.
 * <p>
 * Each resource has its own version, which catches two devices that change the same resource. Two devices can also
 * change different resources and break a rule together, which no version check notices. {@link SyncService} gives
 * every rule checker all the changes of an operation, after the handlers found no version conflict and before
 * anything is applied.
 */
public interface SyncRules {

    /**
     * Returns the stored resources that break a rule together with the operation, using {@link RuleConflicts}.
     * Rejects an operation that breaks a rule with its own changes alone.
     */
    List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes);
}
