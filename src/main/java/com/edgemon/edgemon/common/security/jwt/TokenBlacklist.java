package com.edgemon.edgemon.common.security.jwt;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

// 로그아웃한 Access 토큰의 jti를 그 토큰이 만료될 때까지만 기억.
@RequiredArgsConstructor
@Component
public class TokenBlacklist {

    private static final String KEY_PREFIX = "blacklist:";

    private final StringRedisTemplate stringRedisTemplate;

    public void add(String jti, Duration remaining) {
        if (remaining.isNegative() || remaining.isZero()) {
            return; // 이미 만료된 토큰은 어차피 거부되므로 기록할 필요 없음. (PX 0은 Redis 에러.)
        }

        // opsForValue(), String, SET/GET
        stringRedisTemplate.opsForValue().set(KEY_PREFIX + jti, "1", remaining);
    }

    public boolean contains(String jti) {
        return Boolean.TRUE.equals(stringRedisTemplate.hasKey(KEY_PREFIX + jti));
    }
}
