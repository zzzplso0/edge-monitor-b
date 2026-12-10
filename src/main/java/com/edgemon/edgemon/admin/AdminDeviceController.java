package com.edgemon.edgemon.admin;

import com.edgemon.edgemon.device.DeviceRegistrationService;
import com.edgemon.edgemon.device.DeviceRepository;
import com.edgemon.edgemon.device.DuplicateDeviceCodeException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/admin/devices")
public class AdminDeviceController {

    private final DeviceRegistrationService deviceRegistrationService;
    private final DeviceRepository deviceRepository;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RegisterDeviceResponse register(@Valid @RequestBody RegisterDeviceRequest request) {
        String apiKey = deviceRegistrationService.register(request.deviceCode());
        return new RegisterDeviceResponse(request.deviceCode(), apiKey);
    }

    // Device에는 지연 로딩 필드가 없어 트랜잭션 밖에서 DTO로 바꿔도 안전하다. 장비 수가 적어 페이지 없이 전체를 반환한다.
    @GetMapping
    public List<DeviceResponse> list() {
        return deviceRepository.findAll(Sort.by("deviceCode")).stream()
                .map(DeviceResponse::from)
                .toList();
    }

    @GetMapping("/{deviceCode}")
    public DeviceResponse get(@PathVariable String deviceCode) {
        return deviceRepository.findByDeviceCode(deviceCode)
                .map(DeviceResponse::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    // 도메인 예외를 HTTP 상태로 바꾸는 일은 웹 계층이 맡는다.
    @ExceptionHandler(DuplicateDeviceCodeException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public void handleDuplicate() {
    }
}
