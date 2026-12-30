package io.github.arfathabbas.docassist.documents;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DocumentControllerTest {

    @Test
    void keepsOnlyTheFileNameFromWhatTheBrowserSends() {
        assertThat(DocumentController.displayName("C:\\Users\\me\\report.pdf")).isEqualTo("report.pdf");
        assertThat(DocumentController.displayName("/tmp/../etc/report.pdf")).isEqualTo("report.pdf");
        assertThat(DocumentController.displayName(" report\u0007.pdf ")).isEqualTo("report.pdf");
    }

    @Test
    void fallsBackToADefaultName() {
        assertThat(DocumentController.displayName(null)).isEqualTo("document.pdf");
        assertThat(DocumentController.displayName("  ")).isEqualTo("document.pdf");
        assertThat(DocumentController.displayName("folder/")).isEqualTo("document.pdf");
    }

    @Test
    void trimsVeryLongNames() {
        assertThat(DocumentController.displayName("a".repeat(500) + ".pdf")).hasSize(200);
    }
}
