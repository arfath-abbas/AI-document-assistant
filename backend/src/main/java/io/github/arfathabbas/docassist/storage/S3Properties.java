package io.github.arfathabbas.docassist.storage;

import java.net.URI;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Connection to S3-compatible object storage: SeaweedFS locally, Oracle Object Storage when
 * hosted (its S3 compatibility API), or AWS S3 itself.
 *
 * @param endpoint     the service URL; leave empty for AWS S3
 * @param region       any value for SeaweedFS; the real region for Oracle or AWS
 * @param bucket       created at startup if it doesn't exist
 * @param accessKey    from the environment, never committed
 * @param secretKey    from the environment, never committed
 * @param pathStyle    {@code https://host/bucket/key} addressing, needed by SeaweedFS and Oracle
 */
@ConfigurationProperties("docassist.storage.s3")
public record S3Properties(
        URI endpoint,
        String region,
        String bucket,
        String accessKey,
        String secretKey,
        boolean pathStyle) {
}
