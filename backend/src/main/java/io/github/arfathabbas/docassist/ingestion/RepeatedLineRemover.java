package io.github.arfathabbas.docassist.ingestion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.arfathabbas.docassist.ingestion.PdfTextExtractor.PageText;

/**
 * Removes running headers and footers ("Publication 15 (2027) 33", "Page 33 of 60",
 * "NIST CSWP 29 … February 26, 2024"): lines near the top or bottom of a page that recur on
 * many pages. They carry no meaning, would be repeated in every passage, and blur searches.
 *
 * <p>Lines are compared with digits ignored, so "Page 3 of 60" and "Page 41 of 60" count as
 * the same line. A line is removed only within the first or last {@value #EDGE_LINES}
 * non-blank lines of a page, and only if it recurs there on at least half the pages (and at
 * least {@value #MIN_PAGES}). Short documents are left alone.
 */
final class RepeatedLineRemover {

    static final int EDGE_LINES = 4;
    static final int MIN_PAGES = 3;
    private static final Pattern DIGITS = Pattern.compile("\\d+");
    private static final Pattern SPACES = Pattern.compile("\\s+");

    private RepeatedLineRemover() {
    }

    static List<PageText> clean(List<PageText> pages) {
        if (pages.size() < MIN_PAGES) {
            return pages;
        }
        Map<String, Integer> pagesWithLine = new HashMap<>();
        for (PageText page : pages) {
            Set<String> seen = new HashSet<>();
            for (String line : edgeLines(page.text())) {
                if (seen.add(key(line))) {
                    pagesWithLine.merge(key(line), 1, Integer::sum);
                }
            }
        }
        int threshold = Math.max(MIN_PAGES, (pages.size() + 1) / 2);
        Set<String> repeated = new HashSet<>();
        pagesWithLine.forEach((line, count) -> {
            if (count >= threshold && !line.isBlank()) {
                repeated.add(line);
            }
        });
        if (repeated.isEmpty()) {
            return pages;
        }
        List<PageText> cleaned = new ArrayList<>(pages.size());
        for (PageText page : pages) {
            cleaned.add(new PageText(page.number(), removeEdges(page.text(), repeated)));
        }
        return cleaned;
    }

    private static List<String> edgeLines(String text) {
        List<String> lines = nonBlank(text);
        if (lines.size() <= 2 * EDGE_LINES) {
            return lines;
        }
        List<String> edges = new ArrayList<>(lines.subList(0, EDGE_LINES));
        edges.addAll(lines.subList(lines.size() - EDGE_LINES, lines.size()));
        return edges;
    }

    private static String removeEdges(String text, Set<String> repeated) {
        String[] lines = text.split("\n", -1);
        List<Integer> nonBlank = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].isBlank()) {
                nonBlank.add(i);
            }
        }
        Set<Integer> edge = new HashSet<>();
        for (int i = 0; i < nonBlank.size(); i++) {
            if (i < EDGE_LINES || i >= nonBlank.size() - EDGE_LINES) {
                edge.add(nonBlank.get(i));
            }
        }
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < lines.length; i++) {
            if (edge.contains(i) && repeated.contains(key(lines[i]))) {
                continue;
            }
            out.append(lines[i]);
            if (i < lines.length - 1) {
                out.append('\n');
            }
        }
        return out.toString();
    }

    private static List<String> nonBlank(String text) {
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\n")) {
            if (!line.isBlank()) {
                lines.add(line);
            }
        }
        return lines;
    }

    /** The line with digits and spacing ignored. */
    static String key(String line) {
        return SPACES.matcher(DIGITS.matcher(line.strip()).replaceAll("#")).replaceAll(" ");
    }
}
