package com.liftcode.liftcode_server.account.service;

/**
 * @param subject      the Apple account ID
 * @param refreshToken a token that disconnects LiftCode from that account when revoked
 */
public record AppleAuthorization(String subject, String refreshToken) {}
