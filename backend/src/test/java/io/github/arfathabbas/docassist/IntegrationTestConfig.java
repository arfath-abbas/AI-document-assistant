package io.github.arfathabbas.docassist;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * The whole app with real Postgres + pgvector and SeaweedFS (Testcontainers) and the real
 * embedding model, but a scripted chat model instead of Gemini. Every test class using this
 * shares one Spring context, so the containers and model start once.
 *
 * <p>The background ingestion workers are off here; tests process queued uploads themselves
 * with {@link QueueDrainer}, so they never have to wait or guess timings.
 *
 * <p>Requests through the injected {@code MockMvcTester} are logged in as {@link #USER} by
 * default (a real signed token, see {@link TestJwts}); set the Authorization header to act as
 * someone else.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
        "spring.ai.model.chat=none",
        "docassist.ingestion.workers=0",
        "docassist.ingestion.retry-delay=0s",
        // Every test class shares the users and the day, so question limits are out of the way;
        // LimitsIntegrationTest checks them
        "docassist.limits.questions-per-user-per-day=10000",
        "docassist.limits.questions-per-day=100000",
        "docassist.cleanup.enabled=false",
        "docassist.chat.fallback.api-key="})
@AutoConfigureMockMvc
@ImportTestcontainers({TestcontainersConfiguration.class, TestLogin.class})
@Import({IntegrationTestConfig.TestBeans.class, QueueDrainer.Config.class})
public @interface IntegrationTestConfig {

    String USER = "8f14e45f-ceea-4672-8b2a-1c1f1e3c0a11";

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {

        @Bean
        ScriptedChatModel scriptedChatModel() {
            return new ScriptedChatModel();
        }


        @Bean
        MockMvcBuilderCustomizer loggedInByDefault() {
            return builder -> builder.defaultRequest(
                    MockMvcRequestBuilders.get("/").header(HttpHeaders.AUTHORIZATION, TestJwts.bearer(USER)));
        }
    }
}
