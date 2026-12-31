package io.github.arfathabbas.docassist.embedding;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntConsumer;

import ai.djl.huggingface.tokenizers.Encoding;
import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs bge-small-en-v1.5 in this JVM with ONNX Runtime, so embedding costs no API quota and
 * passage text never leaves the server.
 *
 * <p>As the model card specifies, the embedding is the model's output for the first ([CLS])
 * token, scaled to length 1 (so cosine similarity equals the dot product).
 */
public class OnnxTextEmbedder implements TextEmbedder, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(OnnxTextEmbedder.class);
    private static final String OUTPUT_NAME = "last_hidden_state";

    private final EmbeddingProperties properties;
    private final HuggingFaceTokenizer tokenizer;
    private final OrtEnvironment environment;
    private final OrtSession session;
    private final Set<String> inputNames;

    public OnnxTextEmbedder(EmbeddingProperties properties) {
        this.properties = properties;
        Path dir = properties.modelDir();
        Path tokenizerFile = ModelFiles.ensure(dir, "tokenizer.json", properties.tokenizerUrl(),
                properties.tokenizerSha256());
        Path modelFile = ModelFiles.ensure(dir, "model.onnx", properties.modelUrl(), properties.modelSha256());
        try {
            this.tokenizer = HuggingFaceTokenizer.builder()
                    .optTokenizerPath(tokenizerFile)
                    .optTruncation(true)
                    .optMaxLength(properties.maxTokens())
                    .optPadding(true)
                    .build();
            this.environment = OrtEnvironment.getEnvironment();
            try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
                options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
                if (properties.threads() > 0) {
                    options.setIntraOpNumThreads(properties.threads());
                }
                this.session = environment.createSession(modelFile.toString(), options);
            }
            this.inputNames = session.getInputNames();
            if (!session.getOutputNames().contains(OUTPUT_NAME)) {
                throw new IllegalStateException("Model has no '" + OUTPUT_NAME + "' output; outputs are "
                        + session.getOutputNames());
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not load tokenizer " + tokenizerFile, e);
        } catch (OrtException e) {
            throw new IllegalStateException("Could not load embedding model " + modelFile, e);
        }
        log.info("Embedding model loaded from {} (inputs {})", dir, inputNames);
    }

    @Override
    public List<float[]> embedPassages(List<String> passages, IntConsumer progress) {
        List<float[]> result = new ArrayList<>(passages.size());
        int batchSize = Math.max(1, properties.batchSize());
        for (int from = 0; from < passages.size(); from += batchSize) {
            result.addAll(embedBatch(passages.subList(from, Math.min(from + batchSize, passages.size()))));
            progress.accept(result.size());
        }
        return result;
    }

    @Override
    public float[] embedQuery(String query) {
        return embedBatch(List.of(properties.queryPrefix() + query)).getFirst();
    }

    @Override
    public int dimensions() {
        return properties.dimensions();
    }

    private List<float[]> embedBatch(List<String> texts) {
        Encoding[] encodings = tokenizer.batchEncode(texts);
        int batch = encodings.length;
        long[][] ids = new long[batch][];
        long[][] mask = new long[batch][];
        long[][] types = new long[batch][];
        for (int i = 0; i < batch; i++) {
            ids[i] = encodings[i].getIds();
            mask[i] = encodings[i].getAttentionMask();
            types[i] = encodings[i].getTypeIds();
        }
        Map<String, OnnxTensor> inputs = new HashMap<>();
        try {
            addInput(inputs, "input_ids", ids);
            addInput(inputs, "attention_mask", mask);
            addInput(inputs, "token_type_ids", types);
            try (OrtSession.Result output = session.run(inputs)) {
                OnnxValue hidden = output.get(OUTPUT_NAME).orElseThrow();
                float[][][] tokens = (float[][][]) hidden.getValue();
                List<float[]> embeddings = new ArrayList<>(batch);
                for (float[][] sequence : tokens) {
                    embeddings.add(normalise(sequence[0].clone()));
                }
                return embeddings;
            }
        } catch (OrtException e) {
            throw new IllegalStateException("Embedding model failed", e);
        } finally {
            inputs.values().forEach(OnnxTensor::close);
        }
    }

    private void addInput(Map<String, OnnxTensor> inputs, String name, long[][] values) throws OrtException {
        if (inputNames.contains(name)) {
            inputs.put(name, OnnxTensor.createTensor(environment, values));
        }
    }

    static float[] normalise(float[] vector) {
        double sum = 0;
        for (float v : vector) {
            sum += v * v;
        }
        double length = Math.sqrt(sum);
        if (length > 0) {
            for (int i = 0; i < vector.length; i++) {
                vector[i] = (float) (vector[i] / length);
            }
        }
        return vector;
    }

    @Override
    public void close() throws OrtException {
        try {
            tokenizer.close();
        } finally {
            session.close();
        }
    }
}
