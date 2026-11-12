package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.common.error.ApiException;
import java.util.Locale;
import java.util.Set;

/** At least 12 and at most 128 characters, not the email, not a well-known password. */
final class PasswordPolicy {

    private static final Set<String> COMMON = Set.of("password1234", "123456789012", "qwertyuiopas", "passwordpassword",
            "iloveyou1234", "admin1234567", "welcome12345", "mkhdigital123", "pakistan1234", "karachi12345");

    private PasswordPolicy() { }

    static void check(String password, String email) {
        check(password, email, "password");
    }

    /** Same rules; errors are reported on {@code field} so the form highlights the right input (e.g. newPassword). */
    static void check(String password, String email, String field) {
        if (password == null || password.length() < 12) throw ApiException.field(field, "Use at least 12 characters.");
        if (password.length() > 128) throw ApiException.field(field, "Use at most 128 characters.");
        String lower = password.toLowerCase(Locale.ROOT);
        if (COMMON.contains(lower)) throw ApiException.field(field, "This password is too common. Choose another.");
        if (email != null && lower.contains(email.toLowerCase(Locale.ROOT).split("@")[0]) && email.split("@")[0].length() >= 4) {
            throw ApiException.field(field, "Do not use your email address in the password.");
        }
    }
}
