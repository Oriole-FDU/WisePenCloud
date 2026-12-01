package com.oriole.wisepen.resource.service.impl;

import cn.hutool.core.bean.BeanUtil;
import com.oriole.wisepen.common.core.domain.enums.GroupRoleType;
import com.oriole.wisepen.resource.cache.RedisCacheManager;
import com.oriole.wisepen.resource.domain.dto.req.ResourceRateRequest;
import com.oriole.wisepen.resource.domain.dto.req.ResourceLikeRequest;
import com.oriole.wisepen.resource.domain.dto.req.ResourceReadRequest;
import com.oriole.wisepen.resource.domain.dto.res.ResourceUserInteractionRecordResponse;
import com.oriole.wisepen.resource.domain.entity.ResourceItemEntity;
import com.oriole.wisepen.resource.domain.entity.ResourceUserInteractionRecordEntity;
import com.oriole.wisepen.resource.event.ResourceGroupDashboardMetricEvent;
import com.oriole.wisepen.resource.mq.IResourceEventPublisher;
import com.oriole.wisepen.resource.mq.ResourceClientEventPublisher;
import com.oriole.wisepen.resource.repository.CustomResourceItemRepository;
import com.oriole.wisepen.resource.repository.CustomResourceUserInteractionRecordRepository;
import com.oriole.wisepen.resource.repository.ResourceUserInteractionRecordRepository;
import com.oriole.wisepen.resource.service.IResourceInteractionService;
import com.oriole.wisepen.resource.service.IResourceService;
import com.oriole.wisepen.resource.service.assembler.ResourceInteractionMessageBuilder;
import com.oriole.wisepen.system.api.domain.mq.ClientEventMeta;
import com.oriole.wisepen.system.api.enums.ClientEventType;
import com.oriole.wisepen.system.api.enums.ResourceMetricsChangeType;
import com.oriole.wisepen.user.api.enums.ResourceGroupDashboardMetricType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
@Slf4j
@RequiredArgsConstructor
public class ResourceInteractionServiceImpl implements IResourceInteractionService {

    private final IResourceService resourceService;
    private final ResourceUserInteractionRecordRepository resourceUserInteractRecordRepository;
    private final CustomResourceItemRepository customResourceItemRepository;
    private final CustomResourceUserInteractionRecordRepository customResourceUserInteractionRecordRepository;

    private final RedisCacheManager redisCacheManager;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final IResourceEventPublisher resourceEventPublisher;
    private final ResourceClientEventPublisher clientEventPublisher;

    @Override
    public ResourceUserInteractionRecordResponse getResourceUserInteractionInfo(String resourceId, String userId) {
        ResourceUserInteractionRecordEntity interactionRecord = resourceUserInteractRecordRepository
                .findByUserIdAndResourceId(userId, resourceId)
                .orElseGet(() -> new ResourceUserInteractionRecordEntity(resourceId, userId));
        return BeanUtil.copyProperties(interactionRecord, ResourceUserInteractionRecordResponse.class);
    }

    @Override
    public void changeResourceReadStatus(ResourceReadRequest request, String userId, Map<Long, GroupRoleType> groupRoles) {
        String resourceId = request.getResourceId();
        ResourceItemEntity resourceItemEntity = resourceService.getResourceEntity(request.getResourceId());
        // 检查是否在窗口期中的第一次阅读
        Boolean isFirstReadInWindow = redisCacheManager.isFirstReadInWindow(resourceId, userId);
        if (Boolean.TRUE.equals(isFirstReadInWindow)) {
            customResourceUserInteractionRecordRepository.findAndSetRead(resourceId, userId, true);
            customResourceItemRepository.updateReadCount(resourceId, 1);
            Long actorUserId = Long.valueOf(userId);
            resourceService.listResourceCountableGroupIds(resourceItemEntity.getGroupBinds(), groupRoles).forEach(
                    groupId -> applicationEventPublisher.publishEvent(new ResourceGroupDashboardMetricEvent(groupId, resourceId, actorUserId, ResourceGroupDashboardMetricType.RESOURCE_READ, 1))
            );
            log.info("resource read count incremented. resourceId={} userId={}", resourceId, userId);
            clientEventPublisher.publish(ClientEventType.RESOURCE_METRICS_CHANGED, resourceId,
                    ClientEventMeta.ResourceMetricsChanged.builder().changeType(ResourceMetricsChangeType.READ_COUNT).build());
        }
    }

    @Override
    public void changeResourceLikeStatus(ResourceLikeRequest request, String userId, Map<Long, GroupRoleType> groupRoles) {
        String resourceId = request.getResourceId();
        ResourceItemEntity resourceItemEntity = resourceService.getResourceEntity(request.getResourceId());
        boolean currentLiked = resourceUserInteractRecordRepository
                .findByUserIdAndResourceId(userId, resourceId)
                .map(r -> Boolean.TRUE.equals(r.getLiked()))
                .orElse(false);
        boolean wantLiked = !currentLiked;
        customResourceUserInteractionRecordRepository.findAndSetLiked(resourceId, userId, wantLiked);
        customResourceItemRepository.updateLikeCount(resourceId, wantLiked ? 1 : -1);
        Long actorUserId = Long.valueOf(userId);
        resourceService.listResourceCountableGroupIds(resourceItemEntity.getGroupBinds(), groupRoles).forEach(
                groupId -> applicationEventPublisher.publishEvent(new ResourceGroupDashboardMetricEvent(groupId, resourceId, actorUserId, ResourceGroupDashboardMetricType.RESOURCE_LIKE, wantLiked ? 1 : -1))
        );
        if (wantLiked && !resourceItemEntity.getOwnerId().equals(userId)) {
            resourceEventPublisher.publishUserMessage(ResourceInteractionMessageBuilder.like(resourceItemEntity, userId));
        }
        log.info("resource like toggled. resourceId={} userId={} wantLiked={}", resourceId, userId, wantLiked);
        clientEventPublisher.publish(ClientEventType.RESOURCE_METRICS_CHANGED, resourceId,
                ClientEventMeta.ResourceMetricsChanged.builder().changeType(ResourceMetricsChangeType.LIKE_COUNT).build());
    }

    @Override
    public void changeResourceScore(ResourceRateRequest request, String userId) {
        String resourceId = request.getResourceId();
        resourceService.getResourceEntity(request.getResourceId());
        Integer newScore = request.getScore();
        ResourceUserInteractionRecordEntity oldRecord =
                customResourceUserInteractionRecordRepository.findAndSetScore(resourceId, userId, newScore);
        Integer oldScore = oldRecord == null ? null : oldRecord.getScore();
        if (oldScore == null) { // 首次评分
            customResourceItemRepository.updateScore(resourceId, 1, newScore);
        } else if (!oldScore.equals(newScore)) { // 改分
            customResourceItemRepository.updateScore(resourceId, 0, newScore - oldScore);
        }
        log.info("resource rating changed. resourceId={} userId={} oldScore={} newScore={}",
                resourceId, userId, oldScore, newScore);
        clientEventPublisher.publish(ClientEventType.RESOURCE_METRICS_CHANGED, resourceId,
                ClientEventMeta.ResourceMetricsChanged.builder().changeType(ResourceMetricsChangeType.SCORE_CHANGED).build());
    }
}
