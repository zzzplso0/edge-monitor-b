package com.edgemon.edgemon.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

@RequiredArgsConstructor
@Component
public class RefreshTokenStore {

    private static final String KEY_PREFIX = "refresh:";

    // 저장된 jti가 기대값과 같을 때만 새 jti로 바꾸고 1, 아니면 0. Redis 안에서 한 번에 실행.
    // ARGV[1], [2], [3]은 순서대로 jti, 새 jti, ttl.
    // KEYS[1]은 List.of()로 넘긴 첫 번째 키(refresh:admin)
    private static final RedisScript<Long> ROTATE_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then           -- 지금 저장된 jti가 요청 토큰의 jti와 같으면,
                redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])  -- 새 jti로 바꾸고 만료를 1일로 다시 설정.
                return 1
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate stringRedisTemplate;

    public void save(String username, String jti, Duration ttl) {
        stringRedisTemplate.opsForValue().set(KEY_PREFIX + username, jti, ttl);
    }

    public boolean rotate(String username, String expectedJti, String newJti, Duration ttl) {
        Long result = stringRedisTemplate.execute(ROTATE_SCRIPT, List.of(KEY_PREFIX + username),
                expectedJti, newJti, String.valueOf(ttl.toMillis()));

        return Long.valueOf(1).equals(result);
    }

    public void delete(String username) {
        stringRedisTemplate.delete(KEY_PREFIX + username);
    }
}
