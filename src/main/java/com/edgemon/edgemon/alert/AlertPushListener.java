package com.edgemon.edgemon.alert;

import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@RequiredArgsConstructor
@Component
public class AlertPushListener {

    private static final String ALERT_TOPIC = "/topic/alerts";

    private final SimpMessagingTemplate simpMessagingTemplate;

    // 2. Spring이 시작할 때 @TransactionalEventListener가 붙은 메서드 중 파라미터 타입이 AlertMessage인 것을 찾아 등록해 둠. (그게 push())
    // 3. 트랜잭션이 커밋되면 Spring이 등록된 push()를 호출.
    @TransactionalEventListener(classes = AlertMessage.class) // 트랜잭션이 커밋된 뒤 push()를 실행함.
    public void push(AlertMessage alertMessage) {
        simpMessagingTemplate.convertAndSend(ALERT_TOPIC, alertMessage);
    }
}
