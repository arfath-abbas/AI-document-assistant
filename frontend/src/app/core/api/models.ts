/** Shapes of the backend's JSON (see backend `DocumentSummary` and `Answer`). */

export interface DocumentSummary {
  id: string;
  filename: string;
  sizeBytes: number;
  pageCount: number;
  passageCount: number;
  createdAt: string;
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
