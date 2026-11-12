import { render } from '@testing-library/react';
import type { ReactElement } from 'react';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { AppProviders, createQueryClient } from '@/app/providers';
import { routes } from '@/app/router';

export function renderApp(path: string) {
  const client = createQueryClient();
  client.setDefaultOptions({ queries: { retry: false } });
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  return { router, ...render(<AppProviders client={client}><RouterProvider router={router} /></AppProviders>) };
}

export function renderWithProviders(ui: ReactElement) {
  const client = createQueryClient();
  return render(<AppProviders client={client}>{ui}</AppProviders>);
}
