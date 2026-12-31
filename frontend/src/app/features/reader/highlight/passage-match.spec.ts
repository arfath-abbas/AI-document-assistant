import { TextPiece, locatePassage, markRects } from './passage-match';

/** A line of 10-point text at (x, y) in PDF units (y up), 5 units per character. */
function line(str: string, y: number, x = 50): TextPiece {
  return { str, transform: [10, 0, 0, 10, x, y], width: str.length * 5 };
}

// A US Letter-ish page at scale 1: PDF y goes up, the viewport's y goes down
const viewport = { transform: [1, 0, 0, -1, 0, 800], width: 600, height: 800, scale: 1 };

describe('locatePassage', () => {
  const page = [
    line('Publication 15 (2027) Page 33', 780),
    line('Under the monthly deposit schedule, deposit em-', 700),
    line('ployment taxes on payments made during a month by the', 688),
    line('15th day of the following month. See also Deposits', 676),
    line('Due on Business Days Only, later in this section.', 664),
  ];

  it('finds a passage across lines, with the word break joined', () => {
    const passage =
      'Under the monthly deposit schedule, deposit employment taxes on payments made during a ' +
      'month by the 15th day of the following month.';

    expect(locatePassage(page, passage)).toEqual({ startItem: 1, startOffset: 0, endItem: 3, endOffset: 31 });
  });

  it('ignores soft hyphens, spacing, case and small differences in the middle', () => {
    const soft = [line('Under the monthly deposit schedule, deposit em\u00AD', 700), ...page.slice(2)];
    const passage =
      'UNDER the monthly   deposit schedule, deposit employment TAXES on wages made during a ' +
      'month by the 15th day of the following month.';

    expect(locatePassage(soft, passage)).toEqual({ startItem: 0, startOffset: 0, endItem: 2, endOffset: 31 });
  });

  it('marks the part of a passage that is on the page when the rest is not', () => {
    const passage =
      'Text that only the other reader saw, beside the visible page, which runs on for a good while ' +
      'before the real page starts. Under the monthly deposit schedule, deposit employment taxes on ' +
      'payments made during a month by the 15th day of the following month.';

    expect(locatePassage(page, passage)).toEqual({ startItem: 1, startOffset: 0, endItem: 3, endOffset: 31 });
  });

  it('matches ligatures in the PDF to plain letters', () => {
    expect(locatePassage([line('Encrypt \uFB01nancial data.', 700)], 'financial data')).toEqual({
      startItem: 0,
      startOffset: 8,
      endItem: 0,
      endOffset: 21,
    });
  });

  it('gives up when the passage is not on the page', () => {
    expect(locatePassage(page, 'Nothing like this sentence appears anywhere on the page at all.')).toBeNull();
    expect(locatePassage(page, '  ')).toBeNull();
    expect(locatePassage([], 'monthly deposit')).toBeNull();
  });
});

describe('markRects', () => {
  it('marks just the matched part of a line, as fractions of the page', () => {
    const items = [line('Hello world', 700, 100)];

    const [rect] = markRects(items, { startItem: 0, startOffset: 6, endItem: 0, endOffset: 11 }, viewport);

    expect(rect.left).toBeCloseTo(130 / 600);
    expect(rect.width).toBeCloseTo(25 / 600);
    expect(rect.top).toBeCloseTo((100 - 9.5) / 800);
    expect(rect.height).toBeCloseTo(12 / 800);
  });

  it('draws one mark per line, joining pieces of the same line', () => {
    const items = [line('First part', 700, 50), line(' of the line', 700, 100), line('Second line', 688, 50)];

    const rects = markRects(items, { startItem: 0, startOffset: 0, endItem: 2, endOffset: 11 }, viewport);

    expect(rects).toHaveLength(2);
    expect(rects[0].left).toBeCloseTo(50 / 600);
    expect(rects[0].width).toBeCloseTo(110 / 600);
  });

  it('scales with the viewport', () => {
    const items = [line('Hello', 700, 100)];
    const span = { startItem: 0, startOffset: 0, endItem: 0, endOffset: 5 };
    const doubled = { transform: [2, 0, 0, -2, 0, 1600], width: 1200, height: 1600, scale: 2 };

    expect(markRects(items, span, doubled)[0].left).toBeCloseTo(markRects(items, span, viewport)[0].left);
  });
});
