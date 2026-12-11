package com.edgemon.edgemon.admin;

// apiKey는 평문이다. 발급 응답에서 한 번만 보여 주고 DB에는 해시만 남는다.
public record RegisterDeviceResponse(String deviceCode, String apiKey) {
}
