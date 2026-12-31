/**
 * Finds a cited passage on a rendered PDF page and works out where to draw highlighter marks.
 *
 * The passage text was extracted on the server (PDFBox) and lightly cleaned (hyphenated line
 * breaks joined, running headers removed), so it never matches pdf.js's text exactly. Both
 * sides are therefore reduced to letters and digits only (lower case, ligatures split), which
 * makes "em-\nployment", "em\u00ADployment" and "employment" the same. The passage is then
 * located by short anchors from its start and end, so small differences in the middle don't
 * matter.
 */

/** The parts of a pdf.js text item used here. */
export interface TextPiece {
  str: string;
  /** Text-space to PDF-space matrix [a, b, c, d, e, f]. */
  transform: number[];
  /** Width in PDF units (at scale 1). */
  width: number;
}

/** Where the passage is: from a character in one item to a character in another (end exclusive). */
export interface PassageSpan {
  startItem: number;
  startOffset: number;
  endItem: number;
  endOffset: number;
}

/** A mark, as fractions of the page's width and height (so it scales with the page). */
export interface MarkRect {
  left: number;
  top: number;
  width: number;
  height: number;
}

/** The viewport parts needed (pdf.js `PageViewport` at any scale). */
export interface ViewportLike {
  transform: number[];
  width: number;
  height: number;
  scale: number;
}

const ANCHOR = 24;
const ANCHOR_STEP = 12;
/** An anchor this far in still counts as "the start, slightly different". */
const MAX_STEP_BACK = 48;
const LETTER_OR_DIGIT = /[\p{L}\p{N}]/u;

interface Stream {
  text: string;
  item: number[];
  offset: number[];
}

function normalise(items: readonly string[]): Stream {
  let text = '';
  const item: number[] = [];
  const offset: number[] = [];
  items.forEach((str, i) => {
    let at = 0;
    for (const ch of str) {
      for (const c of ch.normalize('NFKC').toLowerCase()) {
        if (LETTER_OR_DIGIT.test(c)) {
          text += c;
          item.push(i);
          offset.push(at);
        }
      }
      at += ch.length;
    }
  });
  return { text, item, offset };
}

/**
 * Where the passage starts on the page. Tries anchors further and further into the passage:
 * a slightly different first anchor (a few characters off) is made up for by stepping back,
 * but text that isn't on this page at all (only part of the passage is) is not.
 */
function findStart(page: string, passage: string): number | null {
  if (passage.length <= ANCHOR) {
    const at = page.indexOf(passage);
    return at >= 0 ? at : null;
  }
  for (let skip = 0; skip + ANCHOR <= passage.length; skip += ANCHOR_STEP) {
    const at = page.indexOf(passage.slice(skip, skip + ANCHOR));
    if (at >= 0) {
      // Walk back over what still matches, then decide about the rest
      let start = at;
      let unmatched = skip;
      while (unmatched > 0 && start > 0 && page[start - 1] === passage[unmatched - 1]) {
        start--;
        unmatched--;
      }
      return unmatched <= MAX_STEP_BACK ? Math.max(0, start - unmatched) : start;
    }
  }
  return null;
}

/** Where the passage ends on the page (exclusive), searching from its start. */
function findEnd(page: string, passage: string, from: number): number | null {
  if (passage.length <= ANCHOR) {
    return from + passage.length;
  }
  for (let skip = 0; skip + ANCHOR <= passage.length; skip += ANCHOR_STEP) {
    const end = passage.length - skip;
    const at = page.indexOf(passage.slice(end - ANCHOR, end), from);
    if (at >= 0) {
      let stop = at + ANCHOR;
      let unmatched = skip;
      while (unmatched > 0 && stop < page.length && page[stop] === passage[passage.length - unmatched]) {
        stop++;
        unmatched--;
      }
      return Math.min(page.length, unmatched <= MAX_STEP_BACK ? stop + unmatched : stop);
    }
  }
  return null;
}

/** Locates the passage among the page's text items; null if it can't be found. */
export function locatePassage(items: readonly TextPiece[], passage: string): PassageSpan | null {
  const page = normalise(items.map((i) => i.str));
  const wanted = normalise([passage]).text;
  if (!wanted || !page.text) {
    return null;
  }
  const start = findStart(page.text, wanted);
  if (start === null) {
    return null;
  }
  let end = findEnd(page.text, wanted, start) ?? start + wanted.length;
  // An end anchor found far away is a repeat of the phrase, not this passage's end
  if (end - start > wanted.length * 1.5 + 50) {
    end = start + wanted.length;
  }
  end = Math.min(end, page.text.length);
  if (end <= start) {
    return null;
  }
  return {
    startItem: page.item[start],
    startOffset: page.offset[start],
    endItem: page.item[end - 1],
    endOffset: page.offset[end - 1] + 1,
  };
}

function multiply(m: number[], n: number[]): number[] {
  return [
    m[0] * n[0] + m[2] * n[1],
    m[1] * n[0] + m[3] * n[1],
    m[0] * n[2] + m[2] * n[3],
    m[1] * n[2] + m[3] * n[3],
    m[0] * n[4] + m[2] * n[5] + m[4],
    m[1] * n[4] + m[3] * n[5] + m[5],
  ];
}

/**
 * Highlighter marks covering the span, one per line where possible. Horizontal text only
 * (rotated text gets approximate marks).
 */
export function markRects(items: readonly TextPiece[], span: PassageSpan, viewport: ViewportLike): MarkRect[] {
  const rects: MarkRect[] = [];
  for (let i = span.startItem; i <= span.endItem; i++) {
    const item = items[i];
    if (!item || !item.str.trim()) {
      continue;
    }
    const m = multiply(viewport.transform, item.transform);
    const fontHeight = Math.hypot(m[2], m[3]);
    if (!fontHeight) {
      continue;
    }
    const length = item.str.length;
    const from = i === span.startItem ? span.startOffset : 0;
    const to = i === span.endItem ? span.endOffset : length;
    const width = item.width * viewport.scale;
    const left = m[4] + (width * from) / length;
    const right = m[4] + (width * to) / length;
    const top = m[5] - fontHeight * 0.95;
    const rect = {
      left: left / viewport.width,
      top: top / viewport.height,
      width: (right - left) / viewport.width,
      height: (fontHeight * 1.2) / viewport.height,
    };
    if (rect.width > 0) {
      addMerged(rects, rect);
    }
  }
  return rects;
}

/** Joins a mark to the previous one when they're on the same line and close together. */
function addMerged(rects: MarkRect[], rect: MarkRect): void {
  const last = rects.at(-1);
  if (last) {
    const sameLine = Math.abs(last.top - rect.top) < last.height * 0.3;
    const gap = rect.left - (last.left + last.width);
    if (sameLine && gap < 0.02 && gap > -last.width) {
      const left = Math.min(last.left, rect.left);
      const right = Math.max(last.left + last.width, rect.left + rect.width);
      const top = Math.min(last.top, rect.top);
      const bottom = Math.max(last.top + last.height, rect.top + rect.height);
      rects[rects.length - 1] = { left, top, width: right - left, height: bottom - top };
      return;
    }
  }
  rects.push(rect);
}
