import type { ButtonHTMLAttributes, ReactNode } from 'react';
import { cn } from '@/lib/cn';
import { TargetSpinner } from './TargetSpinner';

export type ButtonVariant = 'primary' | 'secondary' | 'ghost' | 'danger';

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  size?: 'sm' | 'md';
  loading?: boolean;
  icon?: ReactNode;
}

/** BB p.26: one primary (MKH Red) button per screen, 6 px radius. */
const variants: Record<ButtonVariant, string> = {
  primary: 'bg-mkh-red text-paper hover:opacity-90',
  secondary: 'bg-paper text-ink border border-ink hover:bg-wash',
  ghost: 'bg-transparent text-ink hover:bg-wash',
  danger: 'bg-paper text-mkh-red border border-mkh-red hover:bg-wash',
};

export function Button({ variant = 'secondary', size = 'md', loading = false, icon, className, children, disabled, type = 'button', ...rest }: ButtonProps) {
  return (
    <button
      type={type}
      disabled={disabled || loading}
      aria-busy={loading || undefined}
      className={cn(
        'inline-flex items-center justify-center gap-2 rounded-[6px] font-semibold transition-[background-color,opacity] disabled:cursor-not-allowed disabled:opacity-50',
        size === 'sm' ? 'h-8 px-3 text-[13px]' : 'h-10 px-4 text-sm',
        variants[variant],
        className,
      )}
      {...rest}
    >
      {loading ? <TargetSpinner size={16} label="" /> : icon}
      {children}
    </button>
  );
}
