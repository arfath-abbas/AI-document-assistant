package io.github.arfathabbas.docassist.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class VectorsTest {

    @Test
    void writesPgvectorTextForm() {
        assertThat(Vectors.toLiteral(new float[] {0.5f, -1f, 1.0E-5f})).isEqualTo("[0.5,-1.0,1.0E-5]");
        assertThat(Vectors.toLiteral(new float[0])).isEqualTo("[]");
    }

    @Test
    void rejectsValuesPostgresCannotStore() {
        assertThatThrownBy(() -> Vectors.toLiteral(new float[] {Float.NaN}))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
