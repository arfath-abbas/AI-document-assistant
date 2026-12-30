package io.github.arfathabbas.docassist;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * The whole app with a real Postgres + pgvector (Testcontainers) and the real embedding
 * model, but a scripted chat model instead of Gemini. Every test class using this shares one
 * Spring context, so the container and model start once.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = "spring.ai.model.chat=none")
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IntegrationTestConfig.ChatModelConfig.class})
public @interface IntegrationTestConfig {

    @TestConfiguration(proxyBeanMethods = false)
    class ChatModelConfig {

        @Bean
        ScriptedChatModel scriptedChatModel() {
            return new ScriptedChatModel();
        }
    }
}
