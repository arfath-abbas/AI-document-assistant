import { SseParser } from './sse-parser';

describe('SseParser', () => {
  it('reads named events with JSON data', () => {
    const parser = new SseParser();

    expect(parser.push('event:token\ndata:{"text":"Hi"}\n\nevent:done\ndata:{}\n\n')).toEqual([
      { event: 'token', data: '{"text":"Hi"}' },
      { event: 'done', data: '{}' },
    ]);
  });

  it('keeps unfinished events until the rest arrives, even mid-line', () => {
    const parser = new SseParser();

    expect(parser.push('event:tok')).toEqual([]);
    expect(parser.push('en\ndata:{"te')).toEqual([]);
    expect(parser.push('xt":"a"}\n')).toEqual([]);
    expect(parser.push('\n')).toEqual([{ event: 'token', data: '{"text":"a"}' }]);
  });

  it('handles CRLF line endings, a space after the colon, comments and multi-line data', () => {
    const parser = new SseParser();

    expect(parser.push(': keep-alive\r\nevent: token\r\ndata: one\r\ndata: two\r\n\r\n')).toEqual([
      { event: 'token', data: 'one\ntwo' },
    ]);
  });

  it('defaults the event name and skips events without data', () => {
    const parser = new SseParser();

    expect(parser.push('event:ping\n\ndata:x\n\n')).toEqual([{ event: 'message', data: 'x' }]);
  });
});
