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

    @Transactional(propagation = Propagation.MANDATORY)
    public void create(AlertType type, String message, Device device, Reading reading) {
        Alert alert = alertRepository.save(new Alert(type, message, device, reading));

        applicationEventPublisher.publishEvent(AlertMessage.from(alert));
    }
}
