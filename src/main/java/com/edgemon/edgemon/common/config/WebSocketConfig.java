package com.edgemon.edgemon.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@EnableWebSocketMessageBroker // STOMP 메시지 처리. (SimpMessagingTemplate 빈이 생김.)
@Configuration
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws"); // 브라우저가 WebSocket으로 처음 연결하는 주소. (대시보드는 nginx를 거쳐 같은 출처로 들어옴.)
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic"); // Spring 안의 메모리 브로커. (/topic/...을 구독한 클라이언트에게 메시지를 나눠 줌.)
        // registry.setApplicationDestinationPrefixes("/app");  // 클라이언트가 서버로 메시지를 보낼 일이 없는 단방향 푸시라서 필요 없음.
    }
}
