package com.liftcode.liftcode_server.auth.service;

/**
 * The claims of a verified Google ID token that the server uses.
 *
 * @param subject the Google account ID ({@code sub}), stable for the account
 * @param name    the account's display name, or null without the {@code profile} scope
 * @param email   the account's email address, or null without the {@code email} scope
 */
public record GoogleAccount(String subject, String name, String email) {}
