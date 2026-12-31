package io.github.arfathabbas.docassist.security;

import java.util.Optional;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * The user the current request acts for: the {@code sub} (subject) claim of their Keycloak
 * token, a stable id that never changes even if they rename themselves. Empty on threads that
 * don't serve a user's request (background workers, startup).
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static Optional<String> id() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken token && token.isAuthenticated()) {
            return Optional.ofNullable(token.getToken().getSubject()).filter(s -> !s.isBlank());
        }
        return Optional.empty();
    }

    /** @throws IllegalStateException if there is no logged-in user (a bug: the URL should require login) */
    public static String require() {
        return id().orElseThrow(() -> new IllegalStateException("No logged-in user on this thread"));
    }
}
