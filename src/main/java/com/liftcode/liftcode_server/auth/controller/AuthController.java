package com.liftcode.liftcode_server.auth.controller;

import com.liftcode.liftcode_server.auth.CurrentUserId;
import com.liftcode.liftcode_server.auth.dto.AppleLoginRequest;
import com.liftcode.liftcode_server.auth.dto.GoogleLoginRequest;
import com.liftcode.liftcode_server.auth.dto.RefreshTokenRequest;
import com.liftcode.liftcode_server.auth.dto.TokenResponse;
import com.liftcode.liftcode_server.auth.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/google")
    public ResponseEntity<TokenResponse> loginWithGoogle(@RequestBody GoogleLoginRequest request) {
        return ResponseEntity.ok(authService.loginWithGoogle(request.idToken()));
    }

    @PostMapping("/apple")
    public ResponseEntity<TokenResponse> loginWithApple(@RequestBody AppleLoginRequest request) {
        return ResponseEntity.ok(authService.loginWithApple(request.identityToken(), request.name()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refresh(@RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok(authService.refresh(request.refreshToken()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestBody RefreshTokenRequest request) {
        authService.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout-all")
    public ResponseEntity<Void> logoutAll(@CurrentUserId UUID userId) {
        authService.logoutAll(userId);
        return ResponseEntity.noContent().build();
    }
}
