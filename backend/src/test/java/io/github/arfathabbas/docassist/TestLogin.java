package io.github.arfathabbas.docassist;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Points the app's token checks at the test key set (see {@link TestJwts}) instead of
 * Keycloak. Use with {@code @ImportTestcontainers({TestcontainersConfiguration.class, TestLogin.class})}.
 */
public final class TestLogin {

    private TestLogin() {
    }

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri", TestJwts::jwkSetUri);
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> TestJwts.ISSUER);
    }
}
