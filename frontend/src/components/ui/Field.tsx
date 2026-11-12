import { useId, type InputHTMLAttributes, type ReactNode, type SelectHTMLAttributes, type TextareaHTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

const control = 'w-full rounded-[6px] border border-line bg-paper px-3 text-[15px] text-ink placeholder:text-steel transition-colors focus:border-ink focus:outline-none aria-[invalid=true]:border-mkh-red disabled:bg-wash';

interface FieldShellProps { label: string; error?: string; hint?: string; required?: boolean; children: (id: string, describedBy?: string) => ReactNode }

export function FieldShell({ label, error, hint, required, children }: FieldShellProps) {
  const id = useId();
  const describedBy = error ? `${id}-error` : hint ? `${id}-hint` : undefined;
  return (
    <div className="flex flex-col gap-1.5">
      <label htmlFor={id} className="text-[13px] font-semibold text-ink">
        {label}{required && <span className="text-mkh-red" aria-hidden="true"> *</span>}
      </label>
      {children(id, describedBy)}
      {error ? <p id={`${id}-error`} role="alert" className="text-[13px] text-mkh-red">{error}</p>
        : hint ? <p id={`${id}-hint`} className="text-[13px] text-steel">{hint}</p> : null}
    </div>
  );
}

type Base = { label: string; error?: string; hint?: string };

export function TextField({ label, error, hint, required, className, ...rest }: Base & InputHTMLAttributes<HTMLInputElement>) {
  return (
    <FieldShell label={label} error={error} hint={hint} required={required}>
      {(id, describedBy) => (
        <input id={id} aria-invalid={error ? true : undefined} aria-describedby={describedBy} required={required} className={cn(control, 'h-10', className)} {...rest} />
      )}
    </FieldShell>
  );
}

export function TextAreaField({ label, error, hint, required, className, ...rest }: Base & TextareaHTMLAttributes<HTMLTextAreaElement>) {
  return (
    <FieldShell label={label} error={error} hint={hint} required={required}>
      {(id, describedBy) => (
        <textarea id={id} aria-invalid={error ? true : undefined} aria-describedby={describedBy} required={required} className={cn(control, 'min-h-24 py-2', className)} {...rest} />
      )}
    </FieldShell>
  );
}

export interface Option { value: string; label: string }

export function SelectField({ label, error, hint, required, options, placeholder, className, ...rest }: Base & SelectHTMLAttributes<HTMLSelectElement> & { options: Option[]; placeholder?: string }) {
  return (
    <FieldShell label={label} error={error} hint={hint} required={required}>
      {(id, describedBy) => (
        <select id={id} aria-invalid={error ? true : undefined} aria-describedby={describedBy} required={required} className={cn(control, 'h-10', className)} {...rest}>
          {placeholder !== undefined && <option value="">{placeholder}</option>}
          {options.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}
        </select>
      )}
    </FieldShell>
  );
}
