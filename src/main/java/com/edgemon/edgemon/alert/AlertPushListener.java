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

    @TransactionalEventListener
    public void push(AlertMessage alertMessage) {
        simpMessagingTemplate.convertAndSend(ALERT_TOPIC, alertMessage);
    }
}
