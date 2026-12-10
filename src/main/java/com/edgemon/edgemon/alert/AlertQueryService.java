package com.edgemon.edgemon.alert;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@RequiredArgsConstructor
@Service
public class AlertQueryService {

    private final AlertRepository alertRepository;

    @Transactional(readOnly = true)
    public List<AlertMessage> findAlerts(Long beforeId, AlertType type, String deviceCode, int size) {
        return alertRepository.search(beforeId, type, deviceCode, Limit.of(size)).stream()
                .map(AlertMessage::from)
                .toList();
    }
}
