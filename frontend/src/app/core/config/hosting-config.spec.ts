import { readFileSync } from 'node:fs';
import { join } from 'node:path';

/**
 * The same security headers live in `public/_headers` (Netlify, Cloudflare Pages) and
 * `vercel.json` (Vercel), which reads another format. This keeps them from drifting apart.
 * Tests run with the frontend folder as working directory.
 */
const read = (path: string) => readFileSync(join(process.cwd(), path), 'utf8');

function headersFile(): Map<string, string> {
  const global = new Map<string, string>();
  let inGlobal = false;
  for (const line of read('public/_headers').split(/\r?\n/)) {
    if (/^\/\*\s*$/.test(line)) {
      inGlobal = true;
    } else if (inGlobal && /^\S/.test(line)) {
      break;
    } else {
      const match = inGlobal ? line.match(/^\s+([A-Za-z-]+):\s*(.+)$/) : null;
      if (match) {
        global.set(match[1], match[2].trim());
      }
    }
  }
  return global;
}

describe('hosting configuration', () => {
  const vercel = JSON.parse(read('vercel.json')) as {
    headers: { source: string; headers: { key: string; value: string }[] }[];
    buildCommand: string;
    outputDirectory: string;
  };

  it('sends the same security headers on every host', () => {
    const fromFile = headersFile();
    const everything = vercel.headers.find((h) => h.source === '/(.*)')!.headers;

    expect(fromFile.has('Content-Security-Policy')).toBe(true);
    expect(Object.fromEntries(everything.map((h) => [h.key, h.value]))).toEqual(Object.fromEntries(fromFile));
  });

  it('builds the same way everywhere, into the folder the hosts publish', () => {
    expect(vercel.buildCommand).toBe('npm run build:hosted');
    expect(vercel.outputDirectory).toBe('dist/ai-document-assistant/browser');
    expect(read('netlify.toml')).toContain('command = "npm run build:hosted"');
    expect(read('netlify.toml')).toContain('publish = "dist/ai-document-assistant/browser"');
  });

  it('sends unknown paths to the app, for the hosts that need it said', () => {
    expect(read('public/_redirects')).toMatch(/^\/\*\s+\/index\.html\s+200$/m);
  });
});
