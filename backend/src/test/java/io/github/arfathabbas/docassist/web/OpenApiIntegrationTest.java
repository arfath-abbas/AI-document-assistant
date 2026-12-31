package io.github.arfathabbas.docassist.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.arfathabbas.docassist.IntegrationTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The API description is public and matches {@code docs/openapi.json}, the copy kept in the
 * repo so the API can be read on GitHub. After changing the API, refresh it with
 * {@code ./mvnw test -Dtest=OpenApiIntegrationTest -Dopenapi.update=true}.
 */
@IntegrationTestConfig
class OpenApiIntegrationTest {

    private static final Path COPY = Path.of("..", "docs", "openapi.json");

    @Autowired
    private MockMvcTester mvc;

    @Test
    void describesTheApiWithoutNeedingALogin() throws IOException {
        MvcTestResult docs = mvc.get().uri("/v3/api-docs").header(HttpHeaders.AUTHORIZATION, "").exchange();

        assertThat(docs).hasStatusOk();
        JsonMapper json = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
        JsonNode api = json.readTree(docs.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(api.path("paths").propertyNames()).contains(
                "/api/documents", "/api/documents/{id}", "/api/documents/{id}/file", "/api/documents/sample",
                "/api/documents/events", "/api/questions", "/api/questions/stream", "/api/usage");
        assertThat(api.path("components").path("securitySchemes").path("keycloak").path("scheme").asString())
                .isEqualTo("bearer");

        String pretty = json.writeValueAsString(api).replace("\r\n", "\n") + "\n";
        if (Boolean.getBoolean("openapi.update") || !Files.exists(COPY)) {
            Files.writeString(COPY, pretty);
        }
        assertThat(Files.readString(COPY).replace("\r\n", "\n"))
                .as("docs/openapi.json is out of date; refresh it with -Dopenapi.update=true")
                .isEqualTo(pretty);
    }

    @Test
    void servesSwaggerUi() {
        assertThat(mvc.get().uri("/swagger-ui/index.html").header(HttpHeaders.AUTHORIZATION, "").exchange())
                .hasStatusOk();
    }
}
