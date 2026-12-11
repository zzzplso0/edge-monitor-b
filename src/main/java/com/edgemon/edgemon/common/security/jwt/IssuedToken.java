package com.edgemon.edgemon.common.security.jwt;

import java.time.Instant;

public record IssuedToken(
        String token,
        String jti,
        Instant expiresAt
) {
}
