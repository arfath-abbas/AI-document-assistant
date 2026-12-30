package io.github.arfathabbas.docassist.embedding;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ModelFilesTest {

    private static final byte[] CONTENT = "model bytes".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path dir;

    private HttpServer server;
    private final AtomicInteger downloads = new AtomicInteger();
    private URI url;
    private String sha256;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/model.onnx", exchange -> {
            downloads.incrementAndGet();
            exchange.sendResponseHeaders(200, CONTENT.length);
            exchange.getResponseBody().write(CONTENT);
            exchange.close();
        });
        server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        url = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/model.onnx");
        Path reference = Files.write(dir.resolve("reference"), CONTENT);
        sha256 = ModelFiles.sha256(reference);
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void downloadsOnceThenReusesTheFile() throws IOException {
        Path first = ModelFiles.ensure(dir.resolve("models"), "model.onnx", url, sha256);
        Path second = ModelFiles.ensure(dir.resolve("models"), "model.onnx", url, sha256);

        assertThat(first).isEqualTo(second);
        assertThat(Files.readAllBytes(first)).isEqualTo(CONTENT);
        assertThat(downloads).hasValue(1);
    }

    @Test
    void replacesAFileWithTheWrongHash() throws IOException {
        Path models = Files.createDirectories(dir.resolve("models"));
        Files.writeString(models.resolve("model.onnx"), "corrupted");

        Path file = ModelFiles.ensure(models, "model.onnx", url, sha256);

        assertThat(Files.readAllBytes(file)).isEqualTo(CONTENT);
        assertThat(downloads).hasValue(1);
    }

    @Test
    void refusesADownloadWithTheWrongHash() {
        assertThatThrownBy(() -> ModelFiles.ensure(dir.resolve("models"), "model.onnx", url, "00".repeat(32)))
                .isInstanceOf(UncheckedIOException.class)
                .hasRootCauseMessage("Downloaded " + url + " has SHA-256 " + sha256 + ", expected " + "00".repeat(32));
        assertThat(dir.resolve("models/model.onnx")).doesNotExist();
    }

    @Test
    void reportsHttpErrors() {
        URI missing = url.resolve("/missing");

        assertThatThrownBy(() -> ModelFiles.ensure(dir.resolve("models"), "model.onnx", missing, sha256))
                .isInstanceOf(UncheckedIOException.class)
                .hasRootCauseMessage("Download of " + missing + " failed with HTTP 404");
    }
}
