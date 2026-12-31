package io.github.arfathabbas.docassist.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import io.github.arfathabbas.docassist.IntegrationTestConfig;
import io.github.arfathabbas.docassist.TestJwts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** Which requests get in: only ones with a valid token from our Keycloak realm, meant for this API. */
@IntegrationTestConfig
class LoginIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    /** Without the default login the other tests get. */
    private MockMvcTester anonymous;

    @BeforeEach
    void setUp() {
        anonymous = MockMvcTester.create(MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build());
    }

    @Test
    void healthIsPublicButTheApiNeedsLogin() {
        assertThat(anonymous.get().uri("/actuator/health")).hasStatusOk();
        var unauthenticated = anonymous.get().uri("/api/documents").exchange();
        assertThat(unauthenticated).hasStatus(401);
        assertThat(unauthenticated.getResponse().getHeader(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer");
        assertThat(anonymous.post().uri("/api/questions/stream")).hasStatus(401);
        assertThat(anonymous.get().uri("/api/documents/events")).hasStatus(401);
    }

    @Test
    void acceptsAValidToken() {
        assertThat(withToken(TestJwts.token("someone", c -> { }))).hasStatusOk();
    }

    @Test
    void refusesTokensThatAreExpiredForeignOrForAnotherApp() {
        Instant past = Instant.now().minusSeconds(3600);
        assertThat(withToken(TestJwts.token("someone", c -> c.issueTime(Date.from(past.minusSeconds(600)))
                .expirationTime(Date.from(past))))).as("expired").hasStatus(401);
        assertThat(withToken(TestJwts.token("someone", c -> c.issuer("http://evil.test/realms/docassist"))))
                .as("other issuer").hasStatus(401);
        assertThat(withToken(TestJwts.token("someone", c -> c.audience(List.of("account")))))
                .as("not meant for this API").hasStatus(401);
        assertThat(withToken(TestJwts.tokenSignedByStranger("someone"))).as("signed with another key").hasStatus(401);
        assertThat(withToken("not-a-jwt")).as("garbage").hasStatus(401);
    }

    @Test
    void allowsTheFrontendsOriginOnly() {
        assertThat(anonymous.options().uri("/api/documents")
                .header(HttpHeaders.ORIGIN, "http://localhost:4201")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization"))
                .hasStatusOk()
                .hasHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:4201");
        assertThat(anonymous.options().uri("/api/documents")
                .header(HttpHeaders.ORIGIN, "https://evil.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .hasStatus(403);
    }

    private org.springframework.test.web.servlet.assertj.MvcTestResult withToken(String token) {
        return anonymous.get().uri("/api/documents").header(HttpHeaders.AUTHORIZATION, "Bearer " + token).exchange();
    }
}
