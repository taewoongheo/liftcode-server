package com.liftcode.liftcode_server.account.controller;

import com.liftcode.liftcode_server.account.dto.DeleteAccountRequest;
import com.liftcode.liftcode_server.account.service.AccountDeletionService;
import com.liftcode.liftcode_server.auth.CurrentUserId;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/account")
@RequiredArgsConstructor
public class AccountController {

    private final AccountDeletionService accountDeletionService;

    @PostMapping("/delete")
    public ResponseEntity<Void> delete(@CurrentUserId UUID userId, @RequestBody DeleteAccountRequest request) {
        accountDeletionService.deleteAccount(userId, request.appleAuthorizationCode());
        return ResponseEntity.noContent().build();
    }
}
