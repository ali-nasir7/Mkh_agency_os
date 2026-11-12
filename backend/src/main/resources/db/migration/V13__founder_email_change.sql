-- One-time change of the existing Founder's sign-in email (production launch).
--
-- Bootstrap only creates a Founder on an empty database and deliberately ignores FOUNDER_EMAIL afterwards,
-- so an existing Founder's address can only change here. Flyway applies this exactly once, in one transaction.
--
-- Preserved: id, password_hash, role, every related record (FKs point at the unchanged id).
-- Not bypassed: the new address has never been verified, so the account returns to PENDING_VERIFICATION.
--   At the next sign-in with the existing password, AuthService.login emails a verification link to the
--   new address; following it makes the account ACTIVE again. Password reset also accepts this status.
-- Sessions issued under the old address are revoked; access tokens are invalidated via permissions_version.
--
-- Fresh installations: no Founder exists yet when migrations run, so this is a no-op and Bootstrap creates
-- the Founder from FOUNDER_EMAIL (set it to the same address).
DO $$
DECLARE
  new_email constant citext := 'kashanmuhammad391@gmail.com';
  f record;
BEGIN
  SELECT id, email, status INTO f FROM app_user WHERE role = 'FOUNDER';
  IF NOT FOUND OR f.email = new_email THEN
    RETURN;
  END IF;
  IF EXISTS (SELECT 1 FROM app_user WHERE email = new_email AND id <> f.id) THEN
    RAISE EXCEPTION 'Founder email change aborted: % already belongs to another account. Nothing was changed.', new_email;
  END IF;

  UPDATE app_user
     SET email = new_email,
         email_verified_at = NULL,
         status = CASE WHEN status = 'ACTIVE' THEN 'PENDING_VERIFICATION' ELSE status END,
         permissions_version = permissions_version + 1,
         version = version + 1
   WHERE id = f.id;

  UPDATE refresh_token SET revoked_at = now() WHERE user_id = f.id AND revoked_at IS NULL;

  INSERT INTO audit_log (actor_profile, action, entity_type, entity_id, before_data, after_data)
  VALUES ('SYSTEM', 'FOUNDER_EMAIL_CHANGED', 'app_user', f.id::text,
          jsonb_build_object('email', f.email::text, 'status', f.status),
          jsonb_build_object('email', new_email::text, 'status',
                             CASE WHEN f.status = 'ACTIVE' THEN 'PENDING_VERIFICATION' ELSE f.status END,
                             'reason', 'Production launch: Founder sign-in address changed (Flyway V13)'));
END $$;
