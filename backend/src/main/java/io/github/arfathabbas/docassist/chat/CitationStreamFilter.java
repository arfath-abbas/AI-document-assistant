package io.github.arfathabbas.docassist.chat;

import java.util.HashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Applies the citation rules of {@link CitationParser} to an answer that arrives in small
 * pieces. A marker can be split across pieces ("... [" then "12]"), so text from an
 * unfinished {@code [} is held back until it's clear whether it is a marker. Made-up numbers
 * are therefore never shown, even for a moment.
 *
 * <p>Not thread-safe: one instance per answer.
 */
final class CitationStreamFilter {

    // Text that could still turn into a marker if more arrives, e.g. "[" or "[1, ".
    // Capped in length so a stray "[" can't hold back the rest of the answer.
    private static final Pattern POSSIBLE_MARKER = Pattern.compile("\\[[\\d\\s,]{0,30}");

    private final int passageCount;
    private final StringBuilder pending = new StringBuilder();

    CitationStreamFilter(int passageCount) {
        this.passageCount = passageCount;
    }

    /** Adds the next piece; returns the text that is now safe to show (may be empty). */
    String push(String piece) {
        pending.append(piece);
        return drain(false);
    }

    /** The answer is complete; returns whatever was still held back. */
    String flush() {
        return drain(true);
    }

    private String drain(boolean end) {
        StringBuilder out = new StringBuilder();
        while (!pending.isEmpty()) {
            int open = pending.indexOf("[");
            if (open < 0) {
                out.append(pending);
                pending.setLength(0);
                break;
            }
            out.append(pending, 0, open);
            pending.delete(0, open);
            Matcher marker = CitationParser.MARKER.matcher(pending);
            if (marker.lookingAt()) {
                out.append(CitationParser.rewrite(marker.group(1), passageCount, new HashSet<>()));
                pending.delete(0, marker.end());
                continue;
            }
            if (!end && POSSIBLE_MARKER.matcher(pending).matches()) {
                break; // wait for more text
            }
            out.append('[');
            pending.deleteCharAt(0);
        }
        return out.toString();
    }
}
