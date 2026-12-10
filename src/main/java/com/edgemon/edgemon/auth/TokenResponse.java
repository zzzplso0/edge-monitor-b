package com.edgemon.edgemon.auth;

public record TokenResponse(
        String accessToken,
        String tokenType,
        long expiresIn
) {
}
