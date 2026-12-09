package com.edgemon.edgemon.common.security;

import com.edgemon.edgemon.device.ApiKeyHasher;
import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.device.DeviceRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

@RequiredArgsConstructor
@Slf4j
public class DeviceApiKeyAuthenticationFilter extends OncePerRequestFilter {

    private static final String API_KEY_HEADER = "X-API-KEY";
    private static final PathPattern READINGS_PATH =
            PathPatternParser.defaultInstance.parse("/api/devices/{deviceCode}/readings");

    private final DeviceRepository deviceRepository;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        String apiKey = request.getHeader(API_KEY_HEADER);

        if (apiKey == null || apiKey.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }

        String deviceCode = extractDeviceCode(request);
        Optional<Device> device = deviceRepository.findByDeviceCode(deviceCode);

        if (device.isPresent() && ApiKeyHasher.matches(apiKey, device.get().getApiKeyHash())) {
            authenticate(device.get().getId());
        } else {
            log.warn("Device authentication failed: deviceCode={}", deviceCode);
        }

        filterChain.doFilter(request, response);
    }

    // 이 필터를 건너뛸지
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) throws ServletException {
        boolean isPost = HttpMethod.POST.matches(request.getMethod());
        boolean isReadingsPath = READINGS_PATH.matches(PathContainer.parsePath(request.getRequestURI()));

        return !(isPost && isReadingsPath); // (POST + readings) 경로가 아니면 건너뜀
    }

    // 패턴의 {deviceCode} 자리에 있던 값을 꺼냄
    private String extractDeviceCode(HttpServletRequest request) {
        PathPattern.PathMatchInfo matchInfo =
                READINGS_PATH.matchAndExtract(PathContainer.parsePath(request.getRequestURI()));

        return matchInfo.getUriVariables().get("deviceCode");
    }

    // "이 요청은 장비 N번"이라고 기록
    private void authenticate(Long deviceId) {
        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                deviceId, null, List.of(new SimpleGrantedAuthority("ROLE_DEVICE")));

        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }
}
