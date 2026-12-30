package io.github.arfathabbas.docassist.embedding;

import java.net.URI;
import java.nio.file.Path;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings for the local embedding model (bge-small-en-v1.5 in ONNX format).
 *
 * @param modelDir        where the model files are kept; downloaded on first start if missing
 * @param modelUrl        pinned download URL of {@code model.onnx}
 * @param modelSha256     expected SHA-256 of {@code model.onnx}
 * @param tokenizerUrl    pinned download URL of {@code tokenizer.json}
 * @param tokenizerSha256 expected SHA-256 of {@code tokenizer.json}
 * @param dimensions      numbers per embedding
 * @param maxTokens       longer input is cut off (the model's limit is 512)
 * @param batchSize       passages embedded per model run
 * @param threads         CPU threads for the model; 0 lets ONNX Runtime decide
 * @param queryPrefix     text the model card says to put before search queries (not passages)
 */
@ConfigurationProperties("docassist.embedding")
public record EmbeddingProperties(
        Path modelDir,
        URI modelUrl,
        String modelSha256,
        URI tokenizerUrl,
        String tokenizerSha256,
        int dimensions,
        int maxTokens,
        int batchSize,
        int threads,
        String queryPrefix) {
}
