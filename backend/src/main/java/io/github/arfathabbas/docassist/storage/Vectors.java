package io.github.arfathabbas.docassist.storage;

/** Converts embeddings to pgvector's text form, e.g. {@code [0.1,-0.2,0.3]}, for {@code ?::vector}. */
public final class Vectors {

    private Vectors() {
    }

    public static String toLiteral(float[] vector) {
        StringBuilder text = new StringBuilder(vector.length * 12);
        text.append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                text.append(',');
            }
            float value = vector[i];
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException("Embedding contains " + value + " at index " + i);
            }
            text.append(value);
        }
        return text.append(']').toString();
    }
}
