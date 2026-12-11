package com.edgemon.edgemon;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

@ConfigurationPropertiesScan
// 인증은 장비 API Key 필터와 관리자 JWT 필터가 맡으므로, Boot의 기본 사용자(랜덤 비밀번호)를 만들지 않는다.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class EdgemonApplication {

	public static void main(String[] args) {
		SpringApplication.run(EdgemonApplication.class, args);
	}

}
