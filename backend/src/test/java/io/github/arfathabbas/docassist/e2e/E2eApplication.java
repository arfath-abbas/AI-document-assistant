package io.github.arfathabbas.docassist.e2e;

import io.github.arfathabbas.docassist.DocAssistApplication;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * The real app for the Playwright end-to-end tests ({@code e2e/}), with one change: a
 * predictable chat model instead of Gemini, so tests need no API key or quota and always
 * get the same answers. Uses the helper services from docker-compose / dev-up.ps1 like a
 * normal local run. Start with:
 *
 * <pre>
 * ./mvnw spring-boot:test-run -Dspring-boot.test-run.main-class=io.github.arfathabbas.docassist.e2e.E2eApplication
 * </pre>
 *
 * (the Playwright config does this itself). Settings: {@code application-e2e.yml}.
 */
public final class E2eApplication {

    private E2eApplication() {
    }

    public static void main(String[] args) {
        SpringApplication.from(DocAssistApplication::main)
                .with(Beans.class)
                .withAdditionalProfiles("e2e")
                .run(args);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Beans {
        @Bean
        ChatModel passageQuotingChatModel() {
            return new PassageQuotingChatModel();
        }
    }
}
