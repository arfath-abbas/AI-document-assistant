package io.github.arfathabbas.docassist;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import io.github.arfathabbas.docassist.ingestion.DocumentProcessor;
import io.github.arfathabbas.docassist.ingestion.JobQueue;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.context.annotation.Import;

/**
 * The whole app with real Postgres + pgvector and SeaweedFS (Testcontainers) and the real
 * embedding model, but a scripted chat model instead of Gemini. Every test class using this
 * shares one Spring context, so the containers and model start once.
 *
 * <p>The background ingestion workers are off here; tests process queued uploads themselves
 * with {@link QueueDrainer}, so they never have to wait or guess timings.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
        "spring.ai.model.chat=none",
        "docassist.ingestion.workers=0",
        "docassist.ingestion.retry-delay=0s"})
@AutoConfigureMockMvc
@ImportTestcontainers(TestcontainersConfiguration.class)
@Import({IntegrationTestConfig.TestBeans.class})
public @interface IntegrationTestConfig {

    @TestConfiguration(proxyBeanMethods = false)
    class TestBeans {

        @Bean
        ScriptedChatModel scriptedChatModel() {
            return new ScriptedChatModel();
        }

        @Bean
        QueueDrainer queueDrainer(JobQueue queue, DocumentProcessor processor) {
            return new QueueDrainer(queue, processor);
        }
    }
}
