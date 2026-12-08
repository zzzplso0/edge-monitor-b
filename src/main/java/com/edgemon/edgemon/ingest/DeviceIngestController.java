package com.edgemon.edgemon.ingest;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RequestMapping("/api/devices")
@RequiredArgsConstructor
@RestController
public class DeviceIngestController {

    private final DeviceIngestService deviceIngestService;

    @PostMapping("/{deviceCode}/readings")
    public ResponseEntity<ReadingResponse> ingest(@AuthenticationPrincipal Long deviceId,
                                                  @Valid @RequestBody ReadingRequest readingRequest)
    {
        boolean deplicate = deviceIngestService.ingest(deviceId, readingRequest);

        return ResponseEntity.ok(new ReadingResponse(deplicate));
    }
}
