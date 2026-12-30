package io.github.arfathabbas.docassist.embedding;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Makes sure a model file exists locally and matches its expected SHA-256, downloading it
 * from a pinned URL if needed. The hash check means a corrupted or swapped file is never
 * loaded.
 */
final class ModelFiles {

    private static final Logger log = LoggerFactory.getLogger(ModelFiles.class);

    private ModelFiles() {
    }

    static Path ensure(Path dir, String fileName, URI url, String expectedSha256) {
        Path target = dir.resolve(fileName);
        try {
            Files.createDirectories(dir);
            if (Files.exists(target)) {
                String actual = sha256(target);
                if (actual.equalsIgnoreCase(expectedSha256)) {
                    return target;
                }
                log.warn("{} has SHA-256 {} instead of {}; downloading it again", target, actual, expectedSha256);
            }
            download(url, dir, target, expectedSha256);
            return target;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not prepare model file " + target, e);
        }
    }

    private static void download(URI url, Path dir, Path target, String expectedSha256) throws IOException {
        log.info("Downloading {} to {}", url, target);
        Path temp = Files.createTempFile(dir, target.getFileName().toString(), ".part");
        try {
            HttpClient client = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(20))
                    .build();
            HttpRequest request = HttpRequest.newBuilder(url).GET().build();
            HttpResponse<Path> response = client.send(request,
                    HttpResponse.BodyHandlers.ofFile(temp));
            if (response.statusCode() != 200) {
                throw new IOException("Download of " + url + " failed with HTTP " + response.statusCode());
            }
            String actual = sha256(temp);
            if (!actual.equalsIgnoreCase(expectedSha256)) {
                throw new IOException("Downloaded " + url + " has SHA-256 " + actual + ", expected " + expectedSha256);
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while downloading " + url, e);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static String sha256(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
