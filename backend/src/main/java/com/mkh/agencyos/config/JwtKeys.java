package com.mkh.agencyos.config;

import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/** Shared HS256 key and issuer for issuing (users module) and validating (security filter) access tokens. */
public final class JwtKeys {
    public static final String ISSUER = "mkh-agency-os";

    private JwtKeys() { }

    public static SecretKey signingKey(AppProperties props) {
        return new SecretKeySpec(Base64.getDecoder().decode(props.jwt().signingKey()), "HmacSHA256");
    }
}
