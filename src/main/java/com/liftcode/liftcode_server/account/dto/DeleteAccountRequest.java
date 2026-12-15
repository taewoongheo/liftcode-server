package com.liftcode.liftcode_server.account.dto;

/**
 * @param appleAuthorizationCode a code from a Sign in with Apple made just before this request. Required when the
 *                               user signs in with Apple; null otherwise.
 */
public record DeleteAccountRequest(String appleAuthorizationCode) {}
