import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { ConfirmDialog } from './Dialog';
import { DataTable } from './DataTable';
import { Status } from './StatusBadge';

describe('Status', () => {
  it('always carries a text label, never colour alone', () => {
    render(<Status value="PARTIALLY_PAID" />);
    expect(screen.getByText('Partially paid')).toBeInTheDocument();
  });
});

describe('ConfirmDialog', () => {
  it('keeps the action disabled until the confirmation word is typed', async () => {
    const onConfirm = vi.fn();
    render(<ConfirmDialog open onOpenChange={() => {}} title="Void payment" message="This cannot be undone." confirmLabel="Void" destructive typedConfirmation="VOID" onConfirm={onConfirm} />);
    const button = screen.getByRole('button', { name: 'Void' });
    expect(button).toBeDisabled();
    await userEvent.type(screen.getByRole('textbox'), 'VOID');
    expect(button).toBeEnabled();
    await userEvent.click(button);
    expect(onConfirm).toHaveBeenCalledOnce();
  });
});

describe('DataTable', () => {
  const columns = [{ id: 'name', header: 'Name', sortField: 'name', cell: (r: { id: string; name: string }) => r.name }];
  it('shows the empty state', () => {
    render(<DataTable caption="Leads" columns={columns} rows={[]} rowKey={(r) => r.id} empty={{ title: 'No leads yet.', message: 'Add one.' }} />);
    expect(screen.getByText('No leads yet.')).toBeInTheDocument();
  });
  it('asks the server for sorting instead of sorting locally', async () => {
    const onSort = vi.fn();
    render(<DataTable caption="Leads" columns={columns} rows={[{ id: '1', name: 'B' }, { id: '2', name: 'A' }]} rowKey={(r) => r.id}
      sort={{ field: 'name', direction: 'asc' }} onSortChange={onSort} empty={{ title: '', message: '' }} />);
    await userEvent.click(screen.getByRole('button', { name: /Name/ }));
    expect(onSort).toHaveBeenCalledWith({ field: 'name', direction: 'desc' });
    expect(screen.getAllByRole('row').slice(1).map((r) => r.textContent)).toEqual(['B', 'A']);
  });
});
