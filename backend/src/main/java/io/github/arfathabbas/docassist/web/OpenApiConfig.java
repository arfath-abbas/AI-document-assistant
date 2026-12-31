package io.github.arfathabbas.docassist.web;

import java.util.Comparator;
import java.util.List;

import io.swagger.v3.oas.models.tags.Tag;
import org.springdoc.core.customizers.OpenApiCustomizer;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The API description served at {@code /v3/api-docs} (Swagger UI at {@code /swagger-ui.html})
 * and kept in the repo as {@code docs/openapi.json}. Every {@code /api} call needs a Keycloak
 * access token; in Swagger UI, paste one with "Authorize".
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

    static final String BEARER = "keycloak";

    @Bean
    OpenAPI docAssistOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("AI Document Assistant API")
                        .version("1")
                        .description("""
                                Upload PDFs, ask questions about them and get answers with citations to the \
                                page and passage they came from. Every user only sees their own documents.

                                Errors are RFC 9457 problem details (`application/problem+json`) whose `detail` \
                                is written for users. Free-demo limits answer 429 (questions, with `Retry-After`) \
                                or 409 (documents), with `limit` naming which one."""))
                // Relative, so the description is the same wherever the app runs
                .servers(List.of(new Server().url("/")))
                .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("A Keycloak access token for the docassist realm (audience docassist-api).")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }

    /** Tags in a fixed order (with {@code springdoc.writer-with-order-by-keys}, the output is stable). */
    @Bean
    OpenApiCustomizer sortedTags() {
        return api -> {
            if (api.getTags() != null) {
                api.getTags().sort(Comparator.comparing(Tag::getName));
            }
        };
    }
}
