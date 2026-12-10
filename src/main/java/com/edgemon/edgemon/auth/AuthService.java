package com.edgemon.edgemon.auth;

import com.edgemon.edgemon.common.security.JwtProperties;
import com.edgemon.edgemon.common.security.JwtProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@RequiredArgsConstructor
@Service
public class AuthService {

    private final AdminRepository adminRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtProvider jwtProvider;
    private final JwtProperties jwtProperties;

    public TokenResponse login(String username, String password) {
        Admin admin = adminRepository.findByUsername(username)
                .orElseThrow(InvalidCredentialsException::new);

        if (!passwordEncoder.matches(password, admin.getPasswordHash())) {
            throw new InvalidCredentialsException();
        }

        String token = jwtProvider.createAccessToken(username);

        return new TokenResponse(token, "Bearer", jwtProperties.accessTokenTtl().getSeconds());
    }
}