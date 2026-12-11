package com.edgemon.edgemon.common.security.jwt;

import java.time.Instant;

public record AdminPrincipal(
        String username,
        String jti,
        Instant expiresAt
) {
}
