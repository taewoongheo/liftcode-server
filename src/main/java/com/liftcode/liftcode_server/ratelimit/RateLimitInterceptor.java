package com.liftcode.liftcode_server.ratelimit;

import com.liftcode.liftcode_server.exception.TooManyRequestsException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.UUID;

/**
 * Limits the requests of each signed-in user, counted by the user ID in the access token. Counting by IP would
 * also stop the people who share an address with the sender, as the users of one mobile carrier often do.
 * Requests without an access token, such as signing in, are not counted here.
 */
@Component
@RequiredArgsConstructor
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RequestRateLimiter rateLimiter;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken token) {
            UUID userId = UUID.fromString(token.getToken().getSubject());
            rateLimiter.tryAcquire(userId).ifPresent(wait -> {
                throw new TooManyRequestsException(wait);
            });
        }
        return true;
    }
}
