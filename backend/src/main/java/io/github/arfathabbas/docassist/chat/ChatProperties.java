package io.github.arfathabbas.docassist.chat;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param topK passages given to the model per question
 */
@ConfigurationProperties("docassist.chat")
public record ChatProperties(int topK) {
}
