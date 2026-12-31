import { apiTokenCondition } from './auth';

describe('apiTokenCondition', () => {
  it('matches only calls to the API on the app\'s own address', () => {
    const { urlPattern } = apiTokenCondition('');

    expect(urlPattern.test('/api/documents')).toBe(true);
    expect(urlPattern.test('/api')).toBe(true);
    expect(urlPattern.test('/app-config.json')).toBe(false);
    expect(urlPattern.test('https://evil.example.com/api/documents')).toBe(false);
  });

  it('matches only calls to the API on its own address, never other sites', () => {
    const { urlPattern } = apiTokenCondition('https://api.example.com');

    expect(urlPattern.test('https://api.example.com/api/documents')).toBe(true);
    expect(urlPattern.test('https://apixexample.com/api/documents')).toBe(false); // the dots aren't wildcards
    expect(urlPattern.test('https://api.example.com.evil.net/api/documents')).toBe(false);
    expect(urlPattern.test('/api/documents')).toBe(false);
  });
});
