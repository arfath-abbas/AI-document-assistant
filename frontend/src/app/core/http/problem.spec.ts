import { HttpErrorResponse } from '@angular/common/http';

import { problemMessage } from './problem';

describe('problemMessage', () => {
  it('uses the detail of a problem response, as an object or as text', () => {
    const detail = 'The PDF is password-protected.';

    expect(problemMessage(new HttpErrorResponse({ status: 422, error: { detail } }))).toBe(detail);
    expect(problemMessage(new HttpErrorResponse({ status: 422, error: JSON.stringify({ detail }) }))).toBe(
      detail,
    );
  });

  it('has friendly fallbacks', () => {
    expect(problemMessage(new HttpErrorResponse({ status: 0 }))).toContain('Could not reach');
    expect(problemMessage(new HttpErrorResponse({ status: 413, error: '' }))).toContain('20 MB');
    expect(problemMessage(new HttpErrorResponse({ status: 500, error: '<html>' }))).toContain(
      'Something went wrong',
    );
    expect(problemMessage(new Error('boom'))).toContain('Something went wrong');
  });
});
