package io.github.arfathabbas.docassist;

import java.time.Duration;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Real Postgres with pgvector and real S3-compatible storage (SeaweedFS) in containers.
 * Use with {@code @ImportTestcontainers(TestcontainersConfiguration.class)}.
 *
 * <p>The containers are static, so they start once per test run and every Spring test
 * context shares them. (Starting a second set for a second context was slower, and Podman
 * on Windows sometimes drops that request.)
 */
public final class TestcontainersConfiguration {

    public static final DockerImageName PGVECTOR =
            DockerImageName.parse("pgvector/pgvector:1.0.0-pg18").asCompatibleSubstituteFor("postgres");
    public static final DockerImageName SEAWEEDFS = DockerImageName.parse("chrislusf/seaweedfs:4.59");
    private static final String S3_ACCESS_KEY = "test-access";
    private static final String S3_SECRET_KEY = "test-secret";

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(PGVECTOR);

    static final GenericContainer<?> SEAWEEDFS_CONTAINER = new GenericContainer<>(SEAWEEDFS)
            .withCommand("mini", "-dir=/data")
            .withEnv("AWS_ACCESS_KEY_ID", S3_ACCESS_KEY)
            .withEnv("AWS_SECRET_ACCESS_KEY", S3_SECRET_KEY)
            .withExposedPorts(8333)
            .waitingFor(Wait.forHttp("/healthz").forPort(8333).withStartupTimeout(Duration.ofMinutes(2)));

    private TestcontainersConfiguration() {
    }

    @DynamicPropertySource
    static void s3Properties(DynamicPropertyRegistry registry) {
        registry.add("docassist.storage.s3.endpoint",
                () -> "http://" + SEAWEEDFS_CONTAINER.getHost() + ":" + SEAWEEDFS_CONTAINER.getMappedPort(8333));
        registry.add("docassist.storage.s3.access-key", () -> S3_ACCESS_KEY);
        registry.add("docassist.storage.s3.secret-key", () -> S3_SECRET_KEY);
    }
}
