import { Marked } from 'marked';

const CITATION = /\[(\d{1,3})\]/g;

function escapeHtml(text: string): string {
  return text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

// Raw HTML in the answer is shown as text, so markup the model copied from a document can't
// add elements to the page. Angular's [innerHTML] sanitiser cleans the result again.
const markdown = new Marked({
  gfm: true,
  breaks: true,
  renderer: {
    html: ({ text }) => escapeHtml(text),
  },
});

/**
 * Renders answer text (simple Markdown with `[n]` citation markers) to HTML. Markers become
 * links with `href="#cite-n"`, which the component handles itself (no navigation).
 */
export function renderAnswer(text: string): string {
  const html = markdown.parse(text, { async: false });
  return html.replace(
    CITATION,
    (_, n: string) => `<a class="cite" href="#cite-${n}" aria-label="Source ${n}">${n}</a>`,
  );
}

/** The citation number of a clicked marker link, or null if the click was elsewhere. */
export function citationFromClick(target: EventTarget | null): number | null {
  if (!(target instanceof Element)) {
    return null;
  }
  const link = target.closest('a.cite');
  const match = link?.getAttribute('href')?.match(/^#cite-(\d+)$/);
  return match ? Number(match[1]) : null;
}
