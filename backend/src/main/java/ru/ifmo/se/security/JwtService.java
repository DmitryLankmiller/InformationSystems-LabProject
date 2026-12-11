package ru.ifmo.se.security;

import java.security.SecureRandom;
import java.text.ParseException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Optional;
import java.util.Set;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.proc.BadJWTException;
import com.nimbusds.jwt.proc.DefaultJWTClaimsVerifier;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import ru.ifmo.se.model.User;
import ru.ifmo.se.model.UserRole;

@ApplicationScoped
public class JwtService {
    private static final String ISSUER = "city-manager";
    private static final String AUDIENCE = "city-manager-api";
    private static final Duration LIFETIME = Duration.ofHours(1);
    private static final JWSHeader HEADER = new JWSHeader.Builder(JWSAlgorithm.HS256)
        .type(JOSEObjectType.JWT).build();

    private MACSigner signer;
    private MACVerifier verifier;
    private DefaultJWTClaimsVerifier<?> claimsVerifier;

    @PostConstruct
    void initialize() {
        byte[] key = signingKey();
        try {
            signer = new MACSigner(key);
            verifier = new MACVerifier(key);
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not initialize JWT signing.", e);
        }
        claimsVerifier = new DefaultJWTClaimsVerifier<>(Set.of(AUDIENCE),
            new JWTClaimsSet.Builder().issuer(ISSUER).build(), Set.of("sub", "exp", "role"), Set.of());
        claimsVerifier.setMaxClockSkew(0);
    }

    public String issue(User user) {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .audience(AUDIENCE)
            .subject(user.getLogin())
            .claim("role", user.getRole().name())
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plus(LIFETIME)))
            .build();
        var jwt = new SignedJWT(HEADER, claims);
        try {
            jwt.sign(signer);
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not sign an access token.", e);
        }
    }

    Optional<Identity> verify(String token) {
        try {
            var jwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm())
                || !JOSEObjectType.JWT.equals(jwt.getHeader().getType()) || !jwt.verify(verifier)) {
                return Optional.empty();
            }
            var claims = jwt.getJWTClaimsSet();
            claimsVerifier.verify(claims, null);
            String login = claims.getSubject();
            String role = claims.getStringClaim("role");
            if (login == null || login.isBlank() || role == null) {
                return Optional.empty();
            }
            return Optional.of(new Identity(login, UserRole.valueOf(role)));
        } catch (ParseException | JOSEException | BadJWTException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private byte[] signingKey() {
        String configured = System.getenv("JWT_SECRET");
        if (configured == null || configured.isBlank()) {
            byte[] generated = new byte[32];
            new SecureRandom().nextBytes(generated);
            return generated;
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(configured);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("JWT_SECRET must be a Base64-encoded key.", e);
        }
        if (key.length < 32) {
            throw new IllegalStateException("JWT_SECRET must contain at least 32 bytes.");
        }
        return key;
    }

    record Identity(String login, UserRole role) {}
}
