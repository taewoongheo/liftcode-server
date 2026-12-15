package com.liftcode.liftcode_server.auth.dto;

import lombok.NonNull;

/**
 * @param identityToken the identity token from Sign in with Apple
 * @param name          the user's name, which Apple gives the app only on the first sign-in; null afterwards
 */
public record AppleLoginRequest(@NonNull String identityToken, String name) {}
