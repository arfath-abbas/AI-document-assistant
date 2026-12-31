/** Shapes of the backend's JSON (see backend `DocumentSummary` and `Answer`). */

/** Where a document is on its way from upload to searchable. */
export type DocumentStatus = 'QUEUED' | 'READING' | 'EMBEDDING' | 'READY' | 'FAILED';

export interface DocumentSummary {
  id: string;
  filename: string;
  sizeBytes: number;
  pageCount: number;
  passageCount: number;
  status: DocumentStatus;
  /** Passages embedded so far, while EMBEDDING. */
  progressDone: number;
  /** Passages to embed, while EMBEDDING. */
  progressTotal: number;
  /** Why it FAILED (or why it's being retried), written for the user. */
  error: string | null;
  createdAt: string;
  /** Changes on every update; the newer one wins when two copies of a document meet. */
  updatedAt: string;
}

export interface Citation {
  /** The marker used in the answer text, e.g. 2 for "[2]". */
  number: number;
  documentId: string;
  filename: string;
  page: number;
  text: string;
}

export interface Answer {
  /** False when the documents don't contain the answer. */
  found: boolean;
  answer: string;
  citations: Citation[];
}

/** One event of a streamed answer: tokens, then exactly one `done` or `error`. */
export type AnswerEvent =
  | { type: 'token'; text: string }
  | { type: 'done'; answer: Answer }
  | { type: 'error'; message: string };
