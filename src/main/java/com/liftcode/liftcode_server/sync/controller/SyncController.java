package com.liftcode.liftcode_server.sync.controller;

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

@Slf4j
@RestController
@RequiredArgsConstructor
public class SyncController {

    private final SyncService syncService;

    @PostMapping("/sync/{userId}/pull")
    public ResponseEntity<PullResponse> pull(
            @PathVariable("userId") UUID userId,
            @RequestBody PullRequest request) {

        PullResponse response = syncService.pull(userId, request);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/sync/{userId}")
    public ResponseEntity<PushResponse> push(
            @PathVariable("userId") UUID userId,
            @RequestBody PushRequest request) {

        PushResponse response = syncService.push(userId, request);
        return ResponseEntity.ok(response);
    }
}
