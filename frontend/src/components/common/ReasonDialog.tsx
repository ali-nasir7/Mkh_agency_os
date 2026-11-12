import { useState } from 'react';
import { Button } from '@/components/ui/Button';
import { Modal } from '@/components/ui/Dialog';
import { TextAreaField } from '@/components/ui/Field';

/** Asks for the reason the API requires (cancel, void, reject, suspend…). */
export function ReasonDialog({ open, onOpenChange, title, message, label = 'Reason', confirmLabel, destructive, optional, pending, onConfirm }: {
  open: boolean; onOpenChange: (o: boolean) => void; title: string; message?: string; label?: string; confirmLabel: string;
  destructive?: boolean; optional?: boolean; pending?: boolean; onConfirm: (reason: string) => void;
}) {
  const [reason, setReason] = useState('');
  const valid = optional || reason.trim().length > 0;
  return (
    <Modal open={open} onOpenChange={(o) => { if (!o) setReason(''); onOpenChange(o); }} title={title} description={message}
      footer={<>
        <Button onClick={() => onOpenChange(false)}>Keep it</Button>
        <Button variant={destructive ? 'danger' : 'primary'} disabled={!valid} loading={pending} onClick={() => onConfirm(reason.trim())}>{confirmLabel}</Button>
      </>}>
      <TextAreaField label={label} required={!optional} value={reason} maxLength={300} rows={3} onChange={(e) => setReason(e.target.value)} />
    </Modal>
  );
}
