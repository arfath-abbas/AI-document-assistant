package io.github.arfathabbas.docassist.embedding;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class EmbeddingConfig {

    /** Loads the model at startup (downloading it once if needed). Tests can swap in a fake. */
    @Bean
    OnnxTextEmbedder textEmbedder(EmbeddingProperties properties) {
        return new OnnxTextEmbedder(properties);
    }
}
