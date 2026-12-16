package com.liftcode.liftcode_server.sync.controller;

import com.liftcode.liftcode_server.auth.CurrentUserId;
import com.liftcode.liftcode_server.sync.dto.initial.InitialSyncResponse;
import com.liftcode.liftcode_server.sync.dto.pull.PullRequest;
import com.liftcode.liftcode_server.sync.dto.pull.PullResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushRequest;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.service.SyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Syncs the data of the user the access token was issued to. The user is not part of the path, so a client
 * cannot read or write another user's data.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class SyncController {

    private final SyncService syncService;

    @PostMapping("/sync/initial")
    public ResponseEntity<InitialSyncResponse> readAll(@CurrentUserId UUID userId) {
        return ResponseEntity.ok(syncService.readAll(userId));
    }

    @PostMapping("/sync/pull")
    public ResponseEntity<PullResponse> pull(
            @CurrentUserId UUID userId,
            @RequestBody PullRequest request) {

        PullResponse response = syncService.pull(userId, request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/sync")
    public ResponseEntity<PushResponse> push(
            @CurrentUserId UUID userId,
            @RequestBody PushRequest request) {

        PushResponse response = syncService.push(userId, request);
        return ResponseEntity.ok(response);
    }
}
