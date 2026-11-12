package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.audit.AuditTrail;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.users.AccessLevel;
import com.mkh.agencyos.users.AccountAdministration;
import com.mkh.agencyos.users.Role;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * First start on an empty database (docs/05 §5): creates the Founder from FOUNDER_* variables and,
 * if EXECUTIVE_ACCOUNT_EMAIL is set, an Executive invitation. When a Founder already exists the
 * variables are ignored, so they can never overwrite credentials.
 */
@Component
class Bootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(Bootstrap.class);

    private final AppUserRepository users;
    private final PasswordEncoder passwords;
    private final AppProperties props;
    private final AccountAdministration admin;
    private final AuditTrail audit;

    Bootstrap(AppUserRepository users, PasswordEncoder passwords, AppProperties props, AccountAdministration admin, AuditTrail audit) {
        this.users = users; this.passwords = passwords; this.props = props; this.admin = admin; this.audit = audit;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        AppProperties.Accounts a = props.accounts();
        if (users.findFirstByRole(Role.FOUNDER).isEmpty()) {
            if (a.founderInitialPassword() == null || a.founderInitialPassword().length() < 12) {
                throw new IllegalStateException("FOUNDER_INITIAL_PASSWORD (at least 12 characters) is required to create the Founder account on first start.");
            }
            AppUser founder = users.save(AppUser.founder(a.founderEmail(), a.founderName() == null ? "Founder" : a.founderName(),
                    passwords.encode(a.founderInitialPassword())));
            audit.record("FOUNDER_BOOTSTRAPPED", "app_user", founder.getId());
            log.info("Founder account created; email verification and a new password are required at first sign-in.");
        }
        String exec = a.executiveAccountEmail();
        if (exec != null && !exec.isBlank() && !users.existsByEmailIgnoreCase(exec.trim())) {
            java.util.UUID founderId = users.findFirstByRole(Role.FOUNDER).map(AppUser::getId).orElse(null);
            admin.invite(new AccountAdministration.NewAccount(exec.trim(), exec.trim().split("@")[0], Role.EMPLOYEE, AccessLevel.EXECUTIVE), founderId);
            log.info("Executive access invitation created from EXECUTIVE_ACCOUNT_EMAIL.");
        }
    }

}
