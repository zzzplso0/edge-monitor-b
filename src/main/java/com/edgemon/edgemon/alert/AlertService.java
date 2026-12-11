package com.edgemon.edgemon.alert;

import com.edgemon.edgemon.device.Device;
import com.edgemon.edgemon.reading.Reading;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Service
public class AlertService {

    private final AlertRepository alertRepository;
    private final ApplicationEventPublisher applicationEventPublisher;

    /*
    * 기본은 REQUIRED, 혼자 커밋되면 안 되는 보조 작업은 MANDATORY로 호출 실수를 막고,
    * 바깥이 실패해도 꼭 남아야 하는 감사 로그 같은 건 REQUIRES_NEW. (REQUIRES_NEW는 커넥션을 두 개 쓰고 바깥이 잡은 락과 충돌할 수 있어 신중하게 사용.)
    *
    * 호출한 쪽이 롤백되면 이것도 롤백돼야 하나? No: REQUIRES_NEW
    * 이 메서드가 혼자 호출돼도 의미가 있나? YES: REQUIRED, NO: MANDATORY
    * */
    @Transactional(propagation = Propagation.MANDATORY) // propagation: 알림이 어느 트랜잭션에 묶이는지 정함.
    public void create(AlertType type, String message, Device device, Reading reading) {
        Alert alert = alertRepository.save(new Alert(type, message, device, reading));

        applicationEventPublisher.publishEvent(AlertMessage.from(alert)); // 1. AlertMessage 타입의 이벤트를 발행.
    }
}
