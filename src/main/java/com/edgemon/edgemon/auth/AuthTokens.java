package com.edgemon.edgemon.auth;

import com.edgemon.edgemon.common.security.jwt.IssuedToken;

public record AuthTokens(
        IssuedToken accessToken,
        IssuedToken refreshToken
) {
}
