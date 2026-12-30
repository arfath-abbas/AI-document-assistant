package io.github.arfathabbas.docassist.chat;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks the {@code [n]} citation markers in a model's answer. Markers that point to a
 * passage the model was given are kept (written as {@code [1][3]}); any other number was
 * made up by the model and is removed, so every citation the user sees is real.
 */
final class CitationParser {

    // [2] or [1, 3] or [1,3]
    static final Pattern MARKER = Pattern.compile("\\[(\\d{1,4}(?:\\s*,\\s*\\d{1,4})*)\\]");
    private static final Pattern SPACE_BEFORE_PUNCTUATION = Pattern.compile("[ \\t]+([.,;:!?])");
    private static final Pattern DOUBLE_SPACE = Pattern.compile("[ \\t]{2,}");

    private CitationParser() {
    }

    /**
     * @param text  cleaned answer text
     * @param cited passage numbers (1-based) in order of first use
     */
    record Parsed(String text, List<Integer> cited) {
    }

    static Parsed parse(String answer, int passageCount) {
        Set<Integer> cited = new LinkedHashSet<>();
        Matcher matcher = MARKER.matcher(answer);
        StringBuilder text = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(text, Matcher.quoteReplacement(rewrite(matcher.group(1), passageCount, cited)));
        }
        matcher.appendTail(text);
        String cleaned = SPACE_BEFORE_PUNCTUATION.matcher(text).replaceAll("$1");
        cleaned = DOUBLE_SPACE.matcher(cleaned).replaceAll(" ").strip();
        return new Parsed(cleaned, new ArrayList<>(cited));
    }

    /**
     * Rewrites the inside of one marker (e.g. {@code "1, 7"}) as {@code [1]}, dropping
     * numbers outside 1..passageCount. Returns an empty string if none are valid.
     *
     * @param cited collects the valid numbers seen
     */
    static String rewrite(String numbers, int passageCount, Set<Integer> cited) {
        StringBuilder replacement = new StringBuilder();
        for (String part : numbers.split(",")) {
            int number = Integer.parseInt(part.strip());
            if (number >= 1 && number <= passageCount) {
                replacement.append('[').append(number).append(']');
                cited.add(number);
            }
        }
        return replacement.toString();
    }
}
