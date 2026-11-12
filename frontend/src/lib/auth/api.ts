import { api } from '../api/client';
import type { LoginResult, Me } from './types';

export const authApi = {
  login: (email: string, password: string) =>
    api<LoginResult>('/auth/login', { method: 'POST', body: { email, password }, anonymous: true }),
  verifyOtp: (challengeId: string, code: string) =>
    api<{ accessToken: string }>('/auth/otp/verify', { method: 'POST', body: { challengeId, code }, anonymous: true }),
  logout: () => api<void>('/auth/logout', { method: 'POST', anonymous: true }),
  me: () => api<Me>('/me'),
  forgotPassword: (email: string) =>
    api<void>('/auth/password/forgot', { method: 'POST', body: { email }, anonymous: true }),
  resetPassword: (token: string, password: string) =>
    api<void>('/auth/password/reset', { method: 'POST', body: { token, password }, anonymous: true }),
  invitation: (token: string) =>
    api<{ email: string; fullName: string; role: string; expiresAt: string }>(`/auth/invitations/${encodeURIComponent(token)}`, { anonymous: true }),
  acceptInvitation: (token: string, password: string) =>
    api<void>(`/auth/invitations/${encodeURIComponent(token)}/accept`, { method: 'POST', body: { password }, anonymous: true }),
  verifyEmail: (token: string) =>
    api<void>('/auth/email/verify', { method: 'POST', body: { token }, anonymous: true }),
  changePassword: (currentPassword: string, newPassword: string) =>
    api<void>('/me/password', { method: 'POST', body: { currentPassword, newPassword } }),
};
