package com.oriole.wisepen.web.app.service;

import com.oriole.wisepen.web.app.domain.dto.res.SingleHtmlPageStateResponse;

import java.util.List;

public interface ISingleHtmlPageStateService {
    SingleHtmlPageStateResponse getState(String resourceId, Long userId, String key);

    void setState(String resourceId, Long userId, String key, String value);

    void removeState(String resourceId, Long userId, String key);

    void deleteByResourceIds(List<String> resourceIds);
}
