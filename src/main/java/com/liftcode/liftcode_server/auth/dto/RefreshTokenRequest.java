package com.liftcode.liftcode_server.auth.dto;

import lombok.NonNull;

public record RefreshTokenRequest(@NonNull String refreshToken) {}
