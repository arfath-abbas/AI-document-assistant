package io.github.arfathabbas.docassist.ingestion;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import io.github.arfathabbas.docassist.ingestion.PdfTextExtractor.PageText;
import org.springframework.stereotype.Component;

/**
 * Splits page text into passages small enough to embed and to quote as a citation.
 *
 * <p>Rules: a passage never crosses a page break (so each has one exact page number); it is
 * built from whole sentences up to about {@code targetWords}; the next passage on the same
 * page starts with the last {@code overlapWords} or so of the previous one, so a fact near a
 * split is still found. Paragraph breaks are kept as blank lines.
 */
@Component
public class PassageSplitter {

    // A word split over two lines: "pay-\nable". PDFs often use a soft hyphen (U+00AD) or the
    // Unicode hyphen (U+2010) instead of "-".
    private static final Pattern HYPHENATED_LINE_BREAK = Pattern.compile("(\\p{L})[-\\u00AD\\u2010][ \\t]*\\n(\\p{Ll})");
    private static final String SOFT_HYPHEN = "\u00AD";
    private static final Pattern PARAGRAPH_BREAK = Pattern.compile("\\n\\s*\\n");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    // Postgres text can't hold NUL, and other control characters only add noise.
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\p{Cc}&&[^\\n\\t]]");

    private final IngestionProperties properties;

    public PassageSplitter(IngestionProperties properties) {
        this.properties = properties;
    }

    /** A passage of one page; {@code page} starts at 1. */
    public record Passage(int page, String text) {
    }

    private record Sentence(String text, int words, boolean endsParagraph) {
    }

    public List<Passage> split(List<PageText> pages) {
        List<PageText> cleaned = properties.removeRepeatedLines() ? RepeatedLineRemover.clean(pages) : pages;
        List<Passage> passages = new ArrayList<>();
        for (PageText page : cleaned) {
            splitPage(page.number(), sentences(page.text()), passages);
        }
        return passages;
    }

    private void splitPage(int page, List<Sentence> sentences, List<Passage> out) {
        int target = properties.targetWords();
        List<Sentence> current = new ArrayList<>();
        int words = 0;
        int carried = 0; // sentences at the start of current that were already in the last passage
        for (Sentence sentence : sentences) {
            if (!current.isEmpty() && words + sentence.words() > target && current.size() > carried) {
                out.add(new Passage(page, join(current)));
                List<Sentence> overlap = overlap(current);
                current = new ArrayList<>(overlap);
                words = overlap.stream().mapToInt(Sentence::words).sum();
                carried = overlap.size();
            }
            current.add(sentence);
            words += sentence.words();
        }
        if (current.size() > carried) {
            out.add(new Passage(page, join(current)));
        }
    }

    /** The trailing sentences of a passage that fit in the overlap budget. */
    private List<Sentence> overlap(List<Sentence> passage) {
        List<Sentence> overlap = new ArrayList<>();
        int words = 0;
        for (int i = passage.size() - 1; i > 0; i--) {
            Sentence sentence = passage.get(i);
            if (words + sentence.words() > properties.overlapWords()) {
                break;
            }
            overlap.addFirst(sentence);
            words += sentence.words();
        }
        return overlap;
    }

    private List<Sentence> sentences(String pageText) {
        String text = CONTROL_CHARS.matcher(pageText.replace("\r\n", "\n").replace('\r', '\n')).replaceAll(" ");
        text = HYPHENATED_LINE_BREAK.matcher(text).replaceAll("$1$2");
        text = text.replace(SOFT_HYPHEN, ""); // any left are invisible break hints, not text
        List<Sentence> sentences = new ArrayList<>();
        for (String paragraph : PARAGRAPH_BREAK.split(text)) {
            String flat = WHITESPACE.matcher(paragraph).replaceAll(" ").strip();
            if (flat.isEmpty()) {
                continue;
            }
            List<String> parts = sentencesOf(flat);
            for (int i = 0; i < parts.size(); i++) {
                addSentence(sentences, parts.get(i), i == parts.size() - 1);
            }
        }
        return sentences;
    }

    private static List<String> sentencesOf(String paragraph) {
        BreakIterator iterator = BreakIterator.getSentenceInstance(Locale.ENGLISH);
        iterator.setText(paragraph);
        List<String> result = new ArrayList<>();
        int start = iterator.first();
        for (int end = iterator.next(); end != BreakIterator.DONE; start = end, end = iterator.next()) {
            String sentence = paragraph.substring(start, end).strip();
            if (!sentence.isEmpty()) {
                result.add(sentence);
            }
        }
        return result;
    }

    /** Adds a sentence, cutting very long ones (e.g. a table read as one line) into pieces. */
    private void addSentence(List<Sentence> sentences, String sentence, boolean endsParagraph) {
        String[] words = WHITESPACE.split(sentence);
        int max = properties.targetWords();
        if (words.length <= max) {
            sentences.add(new Sentence(sentence, words.length, endsParagraph));
            return;
        }
        for (int from = 0; from < words.length; from += max) {
            int to = Math.min(from + max, words.length);
            String piece = String.join(" ", Arrays.copyOfRange(words, from, to));
            sentences.add(new Sentence(piece, to - from, endsParagraph && to == words.length));
        }
    }

    private static String join(List<Sentence> sentences) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < sentences.size(); i++) {
            Sentence sentence = sentences.get(i);
            text.append(sentence.text());
            if (i < sentences.size() - 1) {
                text.append(sentence.endsParagraph() ? "\n\n" : " ");
            }
        }
        return text.toString();
    }
}
