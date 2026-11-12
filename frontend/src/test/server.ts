import { setupServer } from 'msw/node';

/** Test-only HTTP stub. Never imported by application code. */
export const server = setupServer();
