package io.github.arfathabbas.docassist.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.arfathabbas.docassist.IntegrationTestConfig;
import io.github.arfathabbas.docassist.TestcontainersConfiguration;
import io.github.arfathabbas.docassist.ingestion.IngestionWorker;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;

/**
 * A real Keycloak, started from the realm file in {@code keycloak/} that the dev setup uses.
 * Checks the realm is set up safely, and that the app accepts the tokens it really issues.
 */
@SpringBootTest(properties = {"spring.ai.model.chat=none", "docassist.ingestion.workers=0"})
@AutoConfigureMockMvc
@ImportTestcontainers(TestcontainersConfiguration.class)
@Import(IntegrationTestConfig.TestBeans.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class KeycloakLoginIntegrationTest {

    static final GenericContainer<?> KEYCLOAK = new GenericContainer<>("quay.io/keycloak/keycloak:26.8.4")
            .withCommand("start-dev", "--import-realm")
            .withEnv("KC_BOOTSTRAP_ADMIN_USERNAME", "admin")
            .withEnv("KC_BOOTSTRAP_ADMIN_PASSWORD", "admin")
            .withEnv("JAVA_OPTS_KC_HEAP", "-Xmx512m")
            .withCopyFileToContainer(MountableFile.forHostPath("../keycloak/docassist-realm.json"),
                    "/opt/keycloak/data/import/docassist-realm.json")
            .withExposedPorts(8080)
            .waitingFor(Wait.forHttp("/realms/docassist/.well-known/openid-configuration").forPort(8080)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    static {
        KEYCLOAK.start();
    }

    @DynamicPropertySource
    static void keycloakProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> realmUrl());
        registry.add("spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
                () -> realmUrl() + "/protocol/openid-connect/certs");
    }

    private final RestClient http = RestClient.create();

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private IngestionWorker worker;

    @AfterAll
    void stop() {
        worker.stop();
    }

    @Test
    void theRealmUsesTheSafeBrowserLoginFlowOnly() {
        JsonNode client = webClient(adminToken());

        assertThat(client.get("publicClient").asBoolean()).as("browser apps can't keep secrets").isTrue();
        assertThat(client.get("standardFlowEnabled").asBoolean()).isTrue();
        assertThat(client.get("implicitFlowEnabled").asBoolean()).as("old, unsafe flow").isFalse();
        assertThat(client.get("directAccessGrantsEnabled").asBoolean()).as("apps may not collect passwords").isFalse();
        assertThat(client.get("attributes").get("pkce.code.challenge.method").asString()).isEqualTo("S256");
        JsonNode realm = admin(adminToken()).get().uri(keycloakUrl() + "/admin/realms/docassist")
                .retrieve().body(JsonNode.class);
        assertThat(realm.get("registrationAllowed").asBoolean()).as("visitors can sign up").isTrue();
        assertThat(realm.get("bruteForceProtected").asBoolean()).isTrue();
    }

    @Test
    void theAppAcceptsTokensFromTheRealmAndKnowsWhoTheUserIs() {
        String admin = adminToken();
        String username = "reader-" + UUID.randomUUID().toString().substring(0, 8);
        String userId = createUser(admin, username);
        String token = passwordLogin(admin, username);

        assertThat(claim(token, "sub")).as("the app keys data by this id").isEqualTo(userId);
        assertThat(claim(token, "aud")).contains("docassist-api");

        assertThat(mvc.get().uri("/api/documents").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .hasStatusOk().bodyJson()
                .hasPathSatisfying("$.length()", v -> v.assertThat().isEqualTo(0));
        assertThat(mvc.post().uri("/api/questions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"Anything?\"}")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .hasStatusOk();
    }

    // ---- Keycloak admin API -----------------------------------------------------------

    private static String keycloakUrl() {
        return "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080);
    }

    private static String realmUrl() {
        return keycloakUrl() + "/realms/docassist";
    }

    private String adminToken() {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "password");
        form.add("client_id", "admin-cli");
        form.add("username", "admin");
        form.add("password", "admin");
        return http.post().uri(keycloakUrl() + "/realms/master/protocol/openid-connect/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                .retrieve().body(JsonNode.class).get("access_token").asString();
    }

    private RestClient admin(String token) {
        return http.mutate().defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token).build();
    }

    private JsonNode webClient(String admin) {
        return admin(admin).get().uri(keycloakUrl() + "/admin/realms/docassist/clients?clientId=docassist-web")
                .retrieve().body(JsonNode.class).get(0);
    }

    /** @return the user's id (what tokens carry as "sub") */
    private String createUser(String admin, String username) {
        Map<String, Object> user = Map.of(
                "username", username,
                "email", username + "@example.test",
                "firstName", "Test",
                "lastName", "Reader",
                "enabled", true,
                "emailVerified", true,
                "credentials", List.of(Map.of("type", "password", "value", "a-long-test-password", "temporary", false)));
        String location = admin(admin).post().uri(keycloakUrl() + "/admin/realms/docassist/users")
                .contentType(MediaType.APPLICATION_JSON).body(user)
                .retrieve().toBodilessEntity().getHeaders().getLocation().toString();
        return location.substring(location.lastIndexOf('/') + 1);
    }

    /**
     * Logs in with username and password. The realm rightly forbids that for the browser app,
     * so it's switched on for a moment here; the browser uses the code flow, which a test
     * can't click through.
     */
    private String passwordLogin(String admin, String username) {
        JsonNode client = webClient(admin);
        String clientUuid = client.get("id").asString();
        setDirectGrants(admin, clientUuid, true);
        try {
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "password");
            form.add("client_id", "docassist-web");
            form.add("username", username);
            form.add("password", "a-long-test-password");
            form.add("scope", "openid");
            JsonNode tokens = http.post().uri(realmUrl() + "/protocol/openid-connect/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().body(JsonNode.class);
            return tokens.get("access_token").asString();
        } finally {
            setDirectGrants(admin, clientUuid, false);
        }
    }

    /** A claim from the token's middle part (base64url JSON), as text. */
    private static String claim(String token, String name) {
        String payload = new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1]),
                java.nio.charset.StandardCharsets.UTF_8);
        return tools.jackson.databind.json.JsonMapper.builder().build().readTree(payload).get(name).toString()
                .replace("\"", "");
    }

    private void setDirectGrants(String admin, String clientUuid, boolean enabled) {
        admin(admin).put().uri(keycloakUrl() + "/admin/realms/docassist/clients/" + clientUuid)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("clientId", "docassist-web", "directAccessGrantsEnabled", enabled))
                .retrieve().toBodilessEntity();
    }
}
