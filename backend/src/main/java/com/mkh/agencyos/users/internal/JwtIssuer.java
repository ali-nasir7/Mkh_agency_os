package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.common.security.CurrentUsers;
import com.mkh.agencyos.config.AppProperties;
import com.mkh.agencyos.config.JwtKeys;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Instant;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/** Issues 15-minute access tokens (HS256). Claims: subject = user id, profile, permissions version, password-change-required flag. */
@Component
public class JwtIssuer {

    private final JwtEncoder encoder;
    private final AppProperties props;

    public JwtIssuer(AppProperties props) {
        this.props = props;
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(JwtKeys.signingKey(props)));
    }

    public String issue(AppUser user, Instant now) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtKeys.ISSUER)
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plus(props.jwt().accessTtl()))
                .claim(CurrentUsers.PROFILE_CLAIM, user.profileKey())
                .claim("pv", user.getPermissionsVersion())
                .claim(CurrentUsers.PASSWORD_CHANGE_CLAIM, user.isMustChangePassword())
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
