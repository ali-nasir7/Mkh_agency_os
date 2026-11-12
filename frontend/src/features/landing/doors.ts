import { NAVIGATION } from '@/components/layout/navigation';
import type { PermissionRequirement } from '@/lib/permissions';
import type { Me } from '@/lib/auth/types';

/**
 * The three login doors of the MKH Portal landing page (owner's design: Admin / Employee / Growth Partner).
 * A door only pre-selects the login card. It never decides access: there is one sign-in (POST /api/v1/auth/login),
 * and the profile returned by the server decides where the user lands (A-35).
 */
export type Door = 'admin' | 'employee' | 'partner';

export const DOORS: Record<Door, { short: string; small: string; profiles: Me['profile'][] }> = {
  admin: { short: 'Admin', small: 'Founder', profiles: ['FOUNDER'] },
  employee: { short: 'Employee', small: 'Team', profiles: ['EMPLOYEE_EXECUTIVE', 'EMPLOYEE_STANDARD'] },
  partner: { short: 'Growth Partner', small: 'Client', profiles: ['GROWTH_PARTNER'] },
};

export const DOOR_KEYS = Object.keys(DOORS) as Door[];

/**
 * Doors offered on public pages. The admin door is not advertised; it still works at /login?role=admin.
 * This is presentation only, not a security control: the server's profile and permissions decide access.
 */
export const PUBLIC_DOOR_KEYS: Door[] = DOOR_KEYS.filter((d) => d !== 'admin');

/** Tabs for the login card: the public doors, plus the admin door only when it was asked for directly. */
export function visibleDoors(requested: string | null | undefined): Door[] {
  return requested === 'admin' ? DOOR_KEYS : PUBLIC_DOOR_KEYS;
}

export function isDoor(v: string | null | undefined): v is Door {
  return !!v && v in DOORS;
}

export function doorFor(profile: Me['profile']): Door {
  return DOOR_KEYS.find((d) => DOORS[d].profiles.includes(profile)) ?? 'employee';
}

/** The signed-in user's dashboard: the first navigation entry their permissions open (portal home for Growth Partners). */
export function homePath(can: (r: PermissionRequirement) => boolean): string {
  const first = NAVIGATION.flatMap((g) => g.items).find((i) => can(i.requires));
  return first?.path ?? '/account';
}
