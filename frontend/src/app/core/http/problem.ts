import { HttpErrorResponse } from '@angular/common/http';

const FALLBACK = 'Something went wrong. Please try again.';
const OFFLINE = 'Could not reach the server. Check that the backend is running and try again.';

/**
 * A message for the user from a failed request. The backend sends RFC 9457 problem details
 * (`{"title", "detail"}`) whose `detail` is written for users; anything else gets a generic text.
 */
export function problemMessage(error: unknown): string {
  if (!(error instanceof HttpErrorResponse)) {
    return FALLBACK;
  }
  if (error.status === 0) {
    return OFFLINE;
  }
  const body = typeof error.error === 'string' ? tryParse(error.error) : error.error;
  const detail = body && typeof body === 'object' ? (body as { detail?: unknown }).detail : undefined;
  if (typeof detail === 'string' && detail.trim()) {
    return detail;
  }
  if (error.status === 413) {
    return 'The file is too large. The limit is 20 MB.';
  }
  return FALLBACK;
}

function tryParse(text: string): unknown {
  try {
    return JSON.parse(text);
  } catch {
    return undefined;
  }
}
