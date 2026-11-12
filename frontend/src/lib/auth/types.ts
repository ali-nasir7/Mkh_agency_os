import type { ProfileKey } from '../permissions';

export interface Me {
  id: string;
  email: string;
  fullName: string;
  profile: ProfileKey;
  designation: string | null;
  permissions: string[];
  mustChangePassword: boolean;
}

export type LoginResult =
  | { status: 'AUTHENTICATED'; accessToken: string }
  | { status: 'OTP_REQUIRED'; challengeId: string; maskedEmail: string }
  | { status: 'EMAIL_VERIFICATION_REQUIRED'; maskedEmail: string };
