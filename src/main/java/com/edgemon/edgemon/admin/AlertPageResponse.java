package com.edgemon.edgemon.admin;

import com.edgemon.edgemon.alert.AlertMessage;

import java.util.List;

public record AlertPageResponse(List<AlertMessage> alerts, Long nextBeforeId) {

    // 요청한 개수만큼 꽉 찼으면 다음 페이지가 있을 수 있으므로 마지막 id를 커서로 준다. null이면 끝.
    public static AlertPageResponse of(List<AlertMessage> alerts, int size) {
        Long nextBeforeId = alerts.size() == size ? alerts.getLast().id() : null;
        return new AlertPageResponse(alerts, nextBeforeId);
    }
}
