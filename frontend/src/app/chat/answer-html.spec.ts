import { citationFromClick, renderAnswer } from './answer-html';

describe('renderAnswer', () => {
  it('renders Markdown and turns markers into source links', () => {
    const html = renderAnswer('Invoices are due in **45 days** [1][2].');

    expect(html).toContain('<strong>45 days</strong>');
    expect(html).toContain('<a class="cite" href="#cite-1" aria-label="Source 1">1</a>');
    expect(html).toContain('<a class="cite" href="#cite-2" aria-label="Source 2">2</a>');
  });

  it('shows raw HTML from the answer as text instead of adding elements', () => {
    const html = renderAnswer('Look <img src=x onerror=alert(1)> here');

    expect(html).not.toContain('<img');
    expect(html).toContain('&lt;img');
  });

  it('keeps code spans readable', () => {
    expect(renderAnswer('Use `a < b && c`')).toContain('<code>a &lt; b &amp;&amp; c</code>');
  });
});

describe('citationFromClick', () => {
  it('finds the marker number of a clicked link', () => {
    const container = document.createElement('div');
    container.innerHTML = renderAnswer('Fact [3].');
    const link = container.querySelector('a.cite')!;

    expect(citationFromClick(link)).toBe(3);
    expect(citationFromClick(container)).toBeNull();
    expect(citationFromClick(null)).toBeNull();
  });
});
