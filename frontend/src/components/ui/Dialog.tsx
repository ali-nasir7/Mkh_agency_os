import * as RD from '@radix-ui/react-dialog';
import { X } from 'lucide-react';
import { useState, type ReactNode } from 'react';
import { cn } from '@/lib/cn';
import { Button } from './Button';

interface ModalProps { open: boolean; onOpenChange: (open: boolean) => void; title: string; description?: string; children: ReactNode; footer?: ReactNode; side?: 'center' | 'right' }

/** Modal (centre) and Drawer (right) share one accessible implementation. */
export function Modal({ open, onOpenChange, title, description, children, footer, side = 'center' }: ModalProps) {
  return (
    <RD.Root open={open} onOpenChange={onOpenChange}>
      <RD.Portal>
        <RD.Overlay className="fixed inset-0 z-40 bg-ink/40" />
        <RD.Content
          aria-describedby={description ? undefined : undefined}
          className={cn(
            'fixed z-50 flex flex-col bg-paper shadow-[0_8px_32px_rgba(17,17,17,0.16)] focus:outline-none',
            side === 'center'
              ? 'left-1/2 top-1/2 max-h-[90vh] w-[min(560px,calc(100vw-32px))] -translate-x-1/2 -translate-y-1/2 rounded-[6px]'
              : 'right-0 top-0 h-full w-[min(520px,100vw)] border-l border-line',
          )}
        >
          <header className="flex items-start justify-between gap-4 border-b border-line px-6 py-4">
            <div>
              <RD.Title className="text-lg font-extrabold">{title}</RD.Title>
              {description ? <RD.Description className="mt-1 text-sm text-steel">{description}</RD.Description> : <RD.Description className="sr-only">{title}</RD.Description>}
            </div>
            <RD.Close asChild><Button variant="ghost" size="sm" aria-label="Close"><X size={18} /></Button></RD.Close>
          </header>
          <div className="flex-1 overflow-y-auto px-6 py-5">{children}</div>
          {footer && <footer className="flex justify-end gap-2 border-t border-line px-6 py-4">{footer}</footer>}
        </RD.Content>
      </RD.Portal>
    </RD.Root>
  );
}

export function Drawer(props: Omit<ModalProps, 'side'>) {
  return <Modal {...props} side="right" />;
}

interface ConfirmProps {
  open: boolean; onOpenChange: (open: boolean) => void; title: string; message: ReactNode;
  confirmLabel: string; onConfirm: () => Promise<void> | void; destructive?: boolean;
  /** For irreversible financial actions: the user must type this word to enable the button. */
  typedConfirmation?: string;
}

export function ConfirmDialog({ open, onOpenChange, title, message, confirmLabel, onConfirm, destructive, typedConfirmation }: ConfirmProps) {
  const [typed, setTyped] = useState('');
  const [busy, setBusy] = useState(false);
  const blocked = typedConfirmation !== undefined && typed.trim() !== typedConfirmation;
  return (
    <Modal
      open={open}
      onOpenChange={(o) => { if (!o) setTyped(''); onOpenChange(o); }}
      title={title}
      footer={
        <>
          <Button onClick={() => onOpenChange(false)} disabled={busy}>Cancel</Button>
          <Button variant={destructive ? 'danger' : 'primary'} disabled={blocked} loading={busy}
            onClick={async () => { setBusy(true); try { await onConfirm(); onOpenChange(false); } finally { setBusy(false); } }}>
            {confirmLabel}
          </Button>
        </>
      }
    >
      <div className="text-[15px] text-ink">{message}</div>
      {typedConfirmation !== undefined && (
        <label className="mt-4 block text-[13px]">
          Type <strong>{typedConfirmation}</strong> to confirm
          <input value={typed} onChange={(e) => setTyped(e.target.value)} className="mt-1.5 h-10 w-full rounded-[6px] border border-line px-3" />
        </label>
      )}
    </Modal>
  );
}
