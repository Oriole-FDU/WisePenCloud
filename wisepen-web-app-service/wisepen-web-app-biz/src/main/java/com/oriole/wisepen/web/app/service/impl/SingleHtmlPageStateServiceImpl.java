package com.oriole.wisepen.web.app.service.impl;

import cn.hutool.core.util.IdUtil;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.web.app.config.WebAppProperties;
import com.oriole.wisepen.web.app.domain.dto.res.SingleHtmlPageStateResponse;
import com.oriole.wisepen.web.app.domain.entity.SingleHtmlPageStateEntity;
import com.oriole.wisepen.web.app.exception.WebAppError;
import com.oriole.wisepen.web.app.repository.SingleHtmlPageStateRepository;
import com.oriole.wisepen.web.app.service.ISingleHtmlPageStateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.oriole.wisepen.common.core.util.LogIdUtils.summarizeIds;

@Slf4j
@Service
@RequiredArgsConstructor
public class SingleHtmlPageStateServiceImpl implements ISingleHtmlPageStateService {

    private final SingleHtmlPageStateRepository stateRepository;
    private final WebAppProperties webAppProperties;

    @Override
    public SingleHtmlPageStateResponse getState(String resourceId, Long userId, String key) {
        Map<String, String> states = new HashMap<>();
        if (StringUtils.hasText(key)) {
            stateRepository.findByUserIdAndResourceIdAndKey(userId, resourceId, key)
                    .ifPresent(entity -> states.put(entity.getKey(), entity.getValue()));
        } else {
            stateRepository.findByUserIdAndResourceId(userId, resourceId)
                    .forEach(entity -> states.put(entity.getKey(), entity.getValue()));
        }
        return SingleHtmlPageStateResponse.builder()
                .resourceId(resourceId)
                .states(states)
                .build();
    }

    @Override
    public void setState(String resourceId, Long userId, String key, String value) {
        if (value.getBytes(StandardCharsets.UTF_8).length > webAppProperties.getMaxStateValueBytes()) {
            throw new ServiceException(WebAppError.SINGLE_HTML_PAGE_STATE_TOO_LARGE);
        }

        SingleHtmlPageStateEntity existing = stateRepository
                .findByUserIdAndResourceIdAndKey(userId, resourceId, key).orElse(null);
        if (existing != null) {
            existing.setValue(value);
            stateRepository.save(existing);
            log.debug("single HTML page state cached. userId={} resourceId={} key={}", userId, resourceId, key);
            return;
        }

        if (stateRepository.countByUserIdAndResourceId(userId, resourceId) >= webAppProperties.getMaxStateKeysPerPage()) {
            throw new ServiceException(WebAppError.SINGLE_HTML_PAGE_STATE_KEY_LIMIT_EXCEEDED);
        }

        stateRepository.save(SingleHtmlPageStateEntity.builder()
                .singleHtmlPageStateId(IdUtil.fastSimpleUUID())
                .userId(userId)
                .resourceId(resourceId)
                .key(key)
                .value(value)
                .build());
        log.debug("single HTML page state cached. userId={} resourceId={} key={}", userId, resourceId, key);
    }

    @Override
    public void removeState(String resourceId, Long userId, String key) {
        stateRepository.deleteByUserIdAndResourceIdAndKey(userId, resourceId, key);
        log.debug("single HTML page state evicted. userId={} resourceId={} key={}", userId, resourceId, key);
    }

    @Override
    public void deleteByResourceIds(List<String> resourceIds) {
        if (resourceIds == null || resourceIds.isEmpty()) {
            return;
        }
        stateRepository.deleteByResourceIdIn(resourceIds);
        log.info("single HTML page states deleted. count={} resourceIds={}", resourceIds.size(), summarizeIds(resourceIds));
    }
}
