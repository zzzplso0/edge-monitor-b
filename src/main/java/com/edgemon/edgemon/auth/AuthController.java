package com.edgemon.edgemon.auth;

import com.edgemon.edgemon.common.security.jwt.AdminPrincipal;
import com.edgemon.edgemon.common.security.jwt.JwtProperties;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

@RequiredArgsConstructor
@RequestMapping("/api/auth")
@RestController
public class AuthController {

    private static final String REFRESH_COOKIE = "refresh_token";
    private static final String REFRESH_COOKIE_PATH = "/api/auth";

    private final AuthService authService;
    private final JwtProperties jwtProperties;

    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest loginRequest) {
        AuthTokens tokens = authService.login(loginRequest.username(), loginRequest.password());

        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE, tokens.refreshToken().token())
                .maxAge(jwtProperties.refreshTokenTtl())
                .secure(true)
                .httpOnly(true)
                .sameSite("Strict")
                .path(REFRESH_COOKIE_PATH)
                .build();

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(new TokenResponse(tokens.accessToken().token(), "Bearer", jwtProperties.accessTokenTtl().toSeconds()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<TokenResponse> refresh(@CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        if (refreshToken == null) {
            throw new InvalidCredentialsException();
        }

        AuthTokens tokens = authService.refresh(refreshToken);

        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE, tokens.refreshToken().token())
                .maxAge(jwtProperties.refreshTokenTtl())
                .secure(true)
                .httpOnly(true)
                .sameSite("Strict")
                .path(REFRESH_COOKIE_PATH)
                .build();

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(new TokenResponse(tokens.accessToken().token(), "Bearer", jwtProperties.accessTokenTtl().toSeconds()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal AdminPrincipal principal) {
        authService.logout(principal);

        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE)
                .maxAge(Duration.ZERO)
                .secure(true)
                .httpOnly(true)
                .sameSite("Strict")
                .path(REFRESH_COOKIE_PATH)
                .build();

        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .build();
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public void handleUnauthorized() {}

    @ExceptionHandler(DataAccessException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public void handleStoreUnavailable() {}
}