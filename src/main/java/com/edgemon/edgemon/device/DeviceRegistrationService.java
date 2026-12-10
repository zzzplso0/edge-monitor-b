package com.edgemon.edgemon.device;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Base64;

@RequiredArgsConstructor
@Service
public class DeviceRegistrationService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int API_KEY_BYTES = 32;

    private final DeviceRepository deviceRepository;

    // 평문 키는 반환값으로만 내보내고 저장하지 않는다.
    public String register(String deviceCode) {
        String apiKey = generateApiKey();

        try {
            deviceRepository.saveAndFlush(new Device(deviceCode, ApiKeyHasher.hash(apiKey)));
        } catch (DataIntegrityViolationException e) {
            throw new DuplicateDeviceCodeException(deviceCode);
        }

        return apiKey;
    }

    private String generateApiKey() {
        byte[] bytes = new byte[API_KEY_BYTES];
        RANDOM.nextBytes(bytes);

        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
