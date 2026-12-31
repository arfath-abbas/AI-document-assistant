package io.github.arfathabbas.docassist.chat;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The chat client answers are written with: the auto-configured model (Gemini; a scripted
 * stand-in in tests) first, and Groq when Gemini fails, if a Groq key is set.
 *
 * <p>The fallback model isn't a bean: Spring AI builds its {@code ChatClient.Builder} for a
 * single chat model, which stays Gemini (the answer evaluation uses it as judge).
 */
@Configuration(proxyBeanMethods = false)
class ChatConfig {

    private static final Logger log = LoggerFactory.getLogger(ChatConfig.class);

    @Bean
    ChatClient answerChatClient(ChatModel chatModel, ChatProperties properties, Clock clock) {
        ChatProperties.Fallback fallback = properties.fallback();
        ChatModel second = null;
        if (fallback.enabled()) {
            second = openAiCompatible(fallback);
            log.info("Fallback chat model: {} at {}", fallback.model(), fallback.baseUrl());
        } else {
            log.info("No fallback chat model (set GROQ_API_KEY to add one)");
        }
        ChatModel model = new FallbackChatModel(chatModel, second, fallback.primaryCooldown(), clock);
        return ChatClient.builder(model).defaultSystem(AnswerService.SYSTEM_PROMPT).build();
    }

    /** A chat model for an OpenAI-compatible API such as Groq's. */
    static ChatModel openAiCompatible(ChatProperties.Fallback fallback) {
        return OpenAiChatModel.builder()
                .options(OpenAiChatOptions.builder()
                        .baseUrl(fallback.baseUrl())
                        .apiKey(fallback.apiKey())
                        .model(fallback.model())
                        .temperature(0.2)
                        // gpt-oss "thinks" before answering; a little is enough for this task
                        .reasoningEffort("low")
                        .maxRetries(1)
                        .timeout(fallback.timeout())
                        .build())
                .build();
    }
}
