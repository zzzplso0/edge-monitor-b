package com.edgemon.edgemon.common.security.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Component
public class JwtProvider {

    private static final String TYPE_CLAIM = "type";
    private static final String ACCESS = "access";
    private static final String REFRESH = "refresh";

    private final SecretKey secretKey;
    private final Duration accessTokenTtl;
    private final Duration refreshTokenTtl;

    public JwtProvider(JwtProperties jwtProperties) {
        this.secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtProperties.secret()));
        this.accessTokenTtl = jwtProperties.accessTokenTtl();
        this.refreshTokenTtl = jwtProperties.refreshTokenTtl();
    }

    public IssuedToken createAccessToken(String username) {
        return createToken(username, ACCESS, accessTokenTtl);
    }

    public IssuedToken createRefreshToken(String username) {
        return createToken(username, REFRESH, refreshTokenTtl);
    }

    public Claims parseAccessToken(String token) {
        return parseToken(token, ACCESS);
    }

    public Claims parseRefreshToken(String token) {
        return parseToken(token, REFRESH);
    }

    private IssuedToken createToken(String username, String type, Duration tokenTtl) {
        Instant now = Instant.now();

        String jti = UUID.randomUUID().toString();
        Date expiration = Date.from(now.plus(tokenTtl));

        String token = Jwts.builder()
                .subject(username)
                .id(jti)
                .issuedAt(Date.from(now))
                .expiration(expiration)
                .claim(TYPE_CLAIM, type)
                .signWith(secretKey)
                .compact();

        return new IssuedToken(token, jti, expiration.toInstant());
    }

    private Claims parseToken(String token, String type) {
        Claims claims = Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        if (!type.equals(claims.get(TYPE_CLAIM, String.class))) {
            throw new JwtException("Unexpected token type: " + type);
        }

        return claims;
    }
}
