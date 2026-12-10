package com.edgemon.edgemon.common.config;

import com.edgemon.edgemon.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

// 다른 테스트는 스케줄링을 꺼 두어 @Scheduled의 설정 자리표시자(${...})를 해석하지 않는다.
// 여기서만 켜서, 자리표시자가 틀리면 앱처럼 컨텍스트 시작 단계에서 실패하게 한다.
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "edgemon.scheduling.enabled=true")
class SchedulingConfigTest {

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("스케줄링을 켜도 모든 @Scheduled 설정이 해석되어 컨텍스트가 뜬다")
    void givenSchedulingEnabled_whenContextStarts_thenSchedulersRegistered() {
        assertThat(context.getBeansOfType(SchedulingConfig.class)).hasSize(1);
    }
}
