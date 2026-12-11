package com.edgemon.edgemon.common.config;

import com.edgemon.edgemon.common.security.DeviceApiKeyAuthenticationFilter;
import com.edgemon.edgemon.common.security.JwtAuthenticationFilter;
import com.edgemon.edgemon.common.security.JwtProvider;
import com.edgemon.edgemon.common.security.TokenBlacklist;
import com.edgemon.edgemon.device.DeviceRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   DeviceRepository deviceRepository,
                                                   JwtProvider jwtProvider, TokenBlacklist tokenBlacklist) throws Exception
    {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health").permitAll()
                .requestMatchers("/actuator/prometheus").permitAll()
                .requestMatchers("/error").permitAll()

                // HTTP 핸드셰이크 단계에서는 브라우저가 토큰을 실을 수 없음. (핸드 셰이크는 열고, 인증은 STOMP CONNECT에서 함.)
                .requestMatchers("/ws").permitAll()

                .requestMatchers(HttpMethod.POST, "/api/devices/{deviceCode}/readings").hasRole("DEVICE")

                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/logout").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/auth/refresh").permitAll()

                .anyRequest().denyAll())

            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .sessionManagement(session ->
                    session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .exceptionHandling(e -> e
                    .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))

            .addFilterBefore(new DeviceApiKeyAuthenticationFilter(deviceRepository), UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(new JwtAuthenticationFilter(jwtProvider, tokenBlacklist), UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
