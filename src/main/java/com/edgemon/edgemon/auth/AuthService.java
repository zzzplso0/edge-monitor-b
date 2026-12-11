package com.edgemon.edgemon.auth;

import com.edgemon.edgemon.common.security.jwt.*;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;

@RequiredArgsConstructor
@Service
public class AuthService {

    private final AdminRepository adminRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;
    private final JwtProperties jwtProperties;
    private final RefreshTokenStore refreshTokenStore;
    private final TokenBlacklist tokenBlacklist;

    public AuthTokens login(String username, String password) {
        Admin admin = adminRepository.findByUsername(username)
                .orElseThrow(InvalidCredentialsException::new);

        if (!passwordEncoder.matches(password, admin.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }

        IssuedToken access = jwtProvider.createAccessToken(username);
        IssuedToken refresh = jwtProvider.createRefreshToken(username);

        refreshTokenStore.save(username, refresh.jti(), jwtProperties.refreshTokenTtl());

        return new AuthTokens(access, refresh);
    }

    public void logout(AdminPrincipal principal) {
        refreshTokenStore.delete(principal.username());

        Duration between = Duration.between(Instant.now(), principal.expiresAt());

        tokenBlacklist.add(principal.jti(), between);
    }

    public AuthTokens refresh(String refreshToken) {
        IssuedToken newAccessToken;
        IssuedToken newRefreshToken;

        try {
            Claims claims = jwtProvider.parseRefreshToken(refreshToken);

            String username = claims.getSubject();
            String jti = claims.getId();

            newAccessToken = jwtProvider.createAccessToken(username);
            newRefreshToken = jwtProvider.createRefreshToken(username);

            boolean rotate = refreshTokenStore.rotate(username, jti, newRefreshToken.jti(), jwtProperties.refreshTokenTtl());

            if (!rotate) {
                throw new InvalidCredentialsException();
            }
        } catch (JwtException | IllegalArgumentException e) {
            throw new InvalidCredentialsException();
        }

        return new AuthTokens(newAccessToken, newRefreshToken);
    }
}