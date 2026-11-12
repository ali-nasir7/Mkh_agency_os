export interface FieldError { field: string; message: string }

/** RFC 9457 problem details as returned by the backend (docs/01 §4). */
export interface ProblemDetail {
  type?: string;
  title: string;
  status: number;
  detail?: string;
  code: string;
  traceId?: string;
  errors?: FieldError[];
}

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly traceId?: string;
  readonly fieldErrors: FieldError[];

  constructor(problem: ProblemDetail) {
    super(problem.detail ?? problem.title);
    this.name = 'ApiError';
    this.status = problem.status;
    this.code = problem.code;
    this.traceId = problem.traceId;
    this.fieldErrors = problem.errors ?? [];
  }

  static network(): ApiError {
    return new ApiError({ title: 'Network error', status: 0, code: 'NETWORK_ERROR', detail: 'The server could not be reached. Check your connection and try again.' });
  }
}

export function userMessage(error: unknown): string {
  if (error instanceof ApiError) return error.message;
  return 'Something went wrong. Please try again.';
}
