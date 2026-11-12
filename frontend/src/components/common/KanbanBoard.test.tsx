import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { KanbanBoard } from './KanbanBoard';

interface Card { id: string; title: string; locked?: boolean }
const columns = [
  { status: 'TODO', total: 3, items: [{ id: 'a', title: 'Write copy' }, { id: 'b', title: 'Locked card', locked: true }] },
  { status: 'DONE', total: 0, items: [] as Card[] },
];

describe('KanbanBoard', () => {
  it('shows each column with its count and a note when only part is shown', () => {
    render(<KanbanBoard<Card> label="Board" columns={columns} cardKey={(c) => c.id} renderCard={(c) => c.title} onMove={() => {}} />);
    expect(screen.getByRole('region', { name: /: 3$/ })).toBeInTheDocument();
    expect(screen.getByText('Showing 2 of 3. Use the list to see all.')).toBeInTheDocument();
    expect(screen.getByText('Nothing here.')).toBeInTheDocument();
  });

  it('moves a card with the keyboard-accessible "Move to" menu', async () => {
    const onMove = vi.fn();
    render(<KanbanBoard<Card> label="Board" columns={columns} cardKey={(c) => c.id} renderCard={(c) => c.title} onMove={onMove} canMove={(c) => !c.locked} />);
    const card = screen.getByText('Write copy').closest('li')!;
    await userEvent.selectOptions(within(card).getByRole('combobox'), 'DONE');
    expect(onMove).toHaveBeenCalledWith(columns[0]?.items[0], 'DONE');
  });

  it('offers no move control on cards that cannot move', () => {
    render(<KanbanBoard<Card> label="Board" columns={columns} cardKey={(c) => c.id} renderCard={(c) => c.title} onMove={() => {}} canMove={(c) => !c.locked} />);
    const locked = screen.getByText('Locked card').closest('li')!;
    expect(within(locked).queryByRole('combobox')).toBeNull();
    expect(locked).toHaveAttribute('draggable', 'false');
  });
});
