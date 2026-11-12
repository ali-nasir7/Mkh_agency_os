import { z } from 'zod';

export const emailSchema = z.string().trim().min(1, 'Enter your email address.').email('Enter a valid email address.').max(254);

/** Matches the backend policy: at least 12 characters, at most 128. */
export const newPasswordSchema = z.string().min(12, 'Use at least 12 characters.').max(128, 'Use at most 128 characters.');

export const loginSchema = z.object({ email: emailSchema, password: z.string().min(1, 'Enter your password.') });

export const otpSchema = z.object({ code: z.string().trim().regex(/^\d{6}$/, 'Enter the 6-digit code from the email.') });

export const setPasswordSchema = z
  .object({ password: newPasswordSchema, confirm: z.string() })
  .refine((v) => v.password === v.confirm, { path: ['confirm'], message: 'The passwords do not match.' });

export type LoginValues = z.infer<typeof loginSchema>;
export type OtpValues = z.infer<typeof otpSchema>;
export type SetPasswordValues = z.infer<typeof setPasswordSchema>;
