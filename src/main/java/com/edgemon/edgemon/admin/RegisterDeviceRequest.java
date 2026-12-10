package com.edgemon.edgemon.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

// 장비 코드는 URL 경로에 들어가므로 소문자·숫자·하이픈만 허용한다. 길이는 tb_devices.device_code(VARCHAR(50))에 맞춘다.
public record RegisterDeviceRequest(
        @NotBlank @Pattern(regexp = "^[a-z0-9-]{3,50}$") String deviceCode
) {
}
