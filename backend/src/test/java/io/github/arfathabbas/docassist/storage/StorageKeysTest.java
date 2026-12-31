package io.github.arfathabbas.docassist.storage;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class StorageKeysTest {

    @Test
    void usesKeycloakUserIdsAsTheyAre() {
        assertThat(StorageKeys.userFolder("8f14e45f-ceea-4672-8b2a-1c1f1e3c0a11"))
                .isEqualTo("8f14e45f-ceea-4672-8b2a-1c1f1e3c0a11");
    }

    @Test
    void hashesAnythingThatCouldEscapeTheFolder() {
        String folder = StorageKeys.userFolder("../other-user");

        assertThat(folder).startsWith("h-").hasSize(2 + 64).doesNotContain("/", ".");
        assertThat(StorageKeys.userFolder("../other-user")).isEqualTo(folder);
        assertThat(StorageKeys.userFolder("a/b")).isNotEqualTo(folder);
    }
}
