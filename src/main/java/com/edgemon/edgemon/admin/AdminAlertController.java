package com.edgemon.edgemon.admin;

import com.edgemon.edgemon.alert.AlertQueryService;
import com.edgemon.edgemon.alert.AlertType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@RestController
@RequestMapping("/api/admin/alerts")
public class AdminAlertController {

    private final AlertQueryService alertQueryService;

    // 최신순. 다음 페이지는 응답의 nextBeforeId를 beforeId로 넘긴다. size는 1~100(벗어나면 400).
    @GetMapping
    public AlertPageResponse list(@RequestParam(required = false) Long beforeId,
                                  @RequestParam(required = false) AlertType type,
                                  @RequestParam(required = false) String deviceCode,
                                  @RequestParam(defaultValue = "50") @Min(1) @Max(100) int size)
    {
        return AlertPageResponse.of(alertQueryService.findAlerts(beforeId, type, deviceCode, size), size);
    }
}
