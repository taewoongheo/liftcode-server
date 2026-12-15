package com.liftcode.liftcode_server.auth.dto;

import lombok.NonNull;

public record GoogleLoginRequest(@NonNull String idToken) {}
