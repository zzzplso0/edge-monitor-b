package com.edgemon.edgemon.common.config;

import com.edgemon.edgemon.common.security.jwt.StompAuthChannelInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@RequiredArgsConstructor
@EnableWebSocketMessageBroker // STOMP 메시지 처리. (SimpMessagingTemplate 빈이 생김.)
@Configuration
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final StompAuthChannelInterceptor stompAuthChannelInterceptor;

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws"); // 브라우저가 WebSocket으로 처음 연결하는 주소. (대시보드는 nginx를 거쳐 같은 출처로 들어옴.)
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic"); // Spring 안의 메모리 브로커. (/topic/...을 구독한 클라이언트에게 메시지를 나눠 줌.)
        // registry.setApplicationDestinationPrefixes("/app");  // 클라이언트가 서버로 메시지를 보낼 일이 없는 단방향 푸시라서 필요 없음.
    }

    // 채널(클라이언트 → 서버)에 인터셉터를 끼움. (HTTP의 addFilterBefore)
    // 나가는 쪽(서버 → 클라이언트, configureClientOutboundChannel)에는 X. (알림을 보내는 건 서버이고, 받을 자격은 CONNECT에서 이미 확인했기 때문.)
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(stompAuthChannelInterceptor);
    }
}
