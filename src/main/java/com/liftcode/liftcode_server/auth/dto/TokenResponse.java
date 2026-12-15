package com.liftcode.liftcode_server.auth.dto;

import java.util.UUID;

/**
 * @param userId       the signed-in user
 * @param name         the user's stored name, which Apple does not give the app after the first sign-in
 * @param accessToken  sent as {@code Authorization: Bearer} on other requests until it expires
 * @param refreshToken kept by the device to get new access tokens until it signs out
 */
public record TokenResponse(UUID userId, String name, String accessToken, String refreshToken) {}
