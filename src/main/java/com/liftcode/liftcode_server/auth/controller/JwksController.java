package com.liftcode.liftcode_server.auth.controller;

import com.liftcode.liftcode_server.auth.config.AccessTokenKey;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Publishes the public key that checks access tokens, as a JWK set. Another service, such as the exercise asset
 * worker, reads it to check a token, and picks the key by the token's {@code kid}. It holds no private key.
 */
@RestController
public class JwksController {

    private final Map<String, Object> jwks;

    public JwksController(AccessTokenKey accessTokenKey) {
        this.jwks = accessTokenKey.publicJwkSet().toJSONObject();
    }

    @GetMapping("/.well-known/jwks.json")
    public Map<String, Object> jwks() {
        return jwks;
    }
}
