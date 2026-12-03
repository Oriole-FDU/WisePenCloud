package com.oriole.wisepen.resource.service.impl;

import com.oriole.wisepen.common.core.domain.enums.GroupRoleType;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.resource.constant.ResourceConstants;
import com.oriole.wisepen.resource.domain.GroupTagBind;
import com.oriole.wisepen.resource.domain.entity.ResourceItemEntity;
import com.oriole.wisepen.resource.domain.entity.TagEntity;
import com.oriole.wisepen.resource.enums.FileOrganizationLogic;
import com.oriole.wisepen.resource.event.MarketResourceIndexDeleteByResourceAndGroupEvent;
import com.oriole.wisepen.resource.exception.ResourceError;
import com.oriole.wisepen.resource.mq.IResourceEventPublisher;
import com.oriole.wisepen.resource.mq.ResourceClientEventPublisher;
import com.oriole.wisepen.resource.repository.CustomResourceItemRepository;
import com.oriole.wisepen.resource.repository.ResourceItemRepository;
import com.oriole.wisepen.resource.repository.TagRepository;
import com.oriole.wisepen.resource.service.IGroupResService;
import com.oriole.wisepen.resource.service.IResourcePlacementService;
import com.oriole.wisepen.resource.service.IResourceService;
import com.oriole.wisepen.resource.service.ITagService;
import com.oriole.wisepen.system.api.domain.mq.ClientEventMeta;
import com.oriole.wisepen.system.api.enums.ClientEventType;
import com.oriole.wisepen.system.api.enums.ResourceSpaceChangeType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.*;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

import static com.oriole.wisepen.common.core.util.LogIdUtils.summarizeIds;

@Slf4j
@Service
@RequiredArgsConstructor
public class ResourcePlacementServiceImpl implements IResourcePlacementService {

    private final ResourceItemRepository resourceItemRepository;
    private final CustomResourceItemRepository resourceWrites;
    private final TagRepository tagRepository;
    private final CourseOutlineWriteGuard outlineWriteGuard;
    private final IGroupResService groupResService;
    private final ITagService tagService;
    private final IResourceEventPublisher eventPublisher;
    private final ResourceClientEventPublisher clientEventPublisher;
    private final IResourceService resourceService;
    private final ApplicationEventPublisher applicationEventPublisher;

    @Override
    public void setPersonalResourcesPathTag(List<String> resourceIds, String userId, String newPathTagId) {
        String groupId = ResourceConstants.PERSONAL_GROUP_PREFIX + userId;
        // 查找并检查Tag
        TagEntity targetTag = resourceService.findAndValidateTags(groupId, List.of(newPathTagId)).getFirst();
        // 目标节点必须是一个路径节点
        if (!Boolean.TRUE.equals(targetTag.getIsPath())) {
            throw new ServiceException(ResourceError.RESOURCE_TAG_TYPE_INVALID);
        }

        List<ResourceItemEntity> entities = findValidResourceEntities(resourceIds);
        List<ResourceItemEntity> trashedEntities = new ArrayList<>();
        Set<String> strippedGroupIds = new LinkedHashSet<>();
        // 检查目标路径是否属于回收站
        boolean isTrashed = tagService.isNodeInTrash(groupId, newPathTagId) != ITagService.TagType.NOT_IN_TRASH;

        for (ResourceItemEntity entity : entities) {
            List<String> currentTagIds = groupTags(entity, groupId);
            List<String> targetTagIds = new ArrayList<>(currentTagIds == null ? List.of() : currentTagIds);
            if (targetTagIds.isEmpty()) targetTagIds.add(newPathTagId);
            else targetTagIds.set(0, newPathTagId);

            if (!isTrashed) {
                writePersonalTags(entity, groupId, currentTagIds, targetTagIds);
                continue;
            }

            // 回收站会清除小组挂载和 ACL。资源版本匹配后才提交整份状态并通知索引。
            List<GroupTagBind> previousBinds = List.copyOf(entity.getGroupBinds());
            entity.getGroupBinds().removeIf(bind -> !bind.getGroupId().startsWith(ResourceConstants.PERSONAL_GROUP_PREFIX));
            entity.setGroupBinds(resourceService.updateResourceGroupBinds(entity.getGroupBinds(), groupId, targetTagIds));
            entity.setOverrideGrantedActionsMask(null);
            entity.setSpecifiedUsersGrantedActionsMask(null);
            entity.setComputedGroupAcls(null);
            resourceItemRepository.save(entity);
            trashedEntities.add(entity);
            previousBinds.stream().map(GroupTagBind::getGroupId)
                    .filter(id -> !id.startsWith(ResourceConstants.PERSONAL_GROUP_PREFIX))
                    .forEach(strippedGroupIds::add);
            previousBinds.stream().filter(bind -> bind.getMarketSaleInfo() != null)
                    .forEach(bind -> applicationEventPublisher.publishEvent(new MarketResourceIndexDeleteByResourceAndGroupEvent(
                            entity.getResourceId(), bind.getGroupId())));
        }
        log.info("personal resource path moved. affectedResources={} affectedResourceIds={} groupId={} newPathTagId={} trashed={}",
                entities.size(), summarizeIds(entities.stream().map(ResourceItemEntity::getResourceId).toList()),
                groupId, newPathTagId, isTrashed);
        clientEventPublisher.publish(ClientEventType.USER_RESOURCE_SPACE_CHANGED, userId,
                ClientEventMeta.ResourceSpaceChanged.builder()
                        .changeType(isTrashed ? ResourceSpaceChangeType.RESOURCE_TRASHED : ResourceSpaceChangeType.RESOURCE_PATH_CHANGED).resourceIds(resourceIds).targetTagId(newPathTagId).build());
        strippedGroupIds.forEach(strippedGroupId -> clientEventPublisher.publish(ClientEventType.GROUP_RESOURCE_SPACE_CHANGED, strippedGroupId,
                ClientEventMeta.ResourceSpaceChanged.builder().changeType(ResourceSpaceChangeType.RESOURCE_UNMOUNTED).resourceIds(resourceIds).build()));
        for (ResourceItemEntity entity : trashedEntities) {
            eventPublisher.publishAclRecalculateEvent(entity.getResourceId(), "STRIP_GROUP_PERMISSION");
        }
    }

    @Override
    public void movePersonalResourcesToTrash(List<String> resourceIds, String userId) {
        String trashTagId = tagRepository.findByGroupIdAndParentIdAndTagName(
                        ResourceConstants.PERSONAL_GROUP_PREFIX + userId, "0", ResourceConstants.TRASH_TAG_NAME)
                .map(TagEntity::getTagId)
                .orElseThrow(() -> new ServiceException(ResourceError.TAG_NODE_NOT_FOUND));
        setPersonalResourcesPathTag(resourceIds, userId, trashTagId);
    }

    @Override
    public void replacePersonalNormalTags(List<String> resourceIds, String userId, List<String> normalTagIds) {
        String groupId = ResourceConstants.PERSONAL_GROUP_PREFIX + userId;
        List<ResourceItemEntity> entities = findValidResourceEntities(resourceIds);

        // 查找并检查Tag
        List<TagEntity> normalTags = resourceService.findAndValidateTags(groupId, normalTagIds);

        // 普通 Tag 不能是 isPath 节点
        if (normalTags.stream().anyMatch(tag -> Boolean.TRUE.equals(tag.getIsPath()))) {
            throw new ServiceException(ResourceError.RESOURCE_TAG_TYPE_INVALID);
        }

        for (ResourceItemEntity entity : entities) {
            List<String> currentTagIds = groupTags(entity, groupId);
            if (currentTagIds == null || currentTagIds.isEmpty()) {
                throw new ServiceException(ResourceError.RESOURCE_TAG_TYPE_INVALID);
            }

            List<String> targetTagIds = new ArrayList<>();
            targetTagIds.add(currentTagIds.getFirst()); // 保留首 isPath 节点
            targetTagIds.addAll(normalTagIds);

            writePersonalTags(entity, groupId, currentTagIds, targetTagIds);
        }

        log.info("personal resource normal tags replaced. affectedResources={} affectedResourceIds={} groupId={} normalTagCount={}",
                entities.size(), summarizeIds(entities.stream().map(ResourceItemEntity::getResourceId).toList()),
                groupId, normalTagIds == null ? 0 : normalTagIds.size());
        clientEventPublisher.publish(ClientEventType.USER_RESOURCE_SPACE_CHANGED, userId,
                ClientEventMeta.ResourceSpaceChanged.builder().changeType(ResourceSpaceChangeType.RESOURCE_TAGS_CHANGED).resourceIds(resourceIds).tagIds(normalTagIds).build());
    }

    @Override
    public void mountResourcesToGroup(List<String> resourceIds, String groupId, String userId, GroupRoleType groupRole, String targetTagId) {
        outlineWriteGuard.run(groupId, lease -> mountResourcesToGroupLocked(lease, resourceIds, groupId, userId, groupRole, targetTagId));
    }

    private void mountResourcesToGroupLocked(CourseOutlineWriteGuard.Lease lease, List<String> resourceIds,
                                             String groupId, String userId, GroupRoleType groupRole, String targetTagId) {
        // 查找并检查Tag
        List<TagEntity> targetTags = resourceService.findAndValidateTags(groupId, List.of(targetTagId));
        List<ResourceItemEntity> entities = findValidResourceEntities(resourceIds);

        // 检查是否有权限挂载
        if (groupRole == null || groupRole == GroupRoleType.NOT_MEMBER) {
            throw new ServiceException(ResourceError.BIND_RESOURCE_TO_TAG_NODE_DENIED);
        }
        if (groupRole != GroupRoleType.ADMIN && groupRole != GroupRoleType.OWNER) {
            resourceService.checkGroupMemberTagMountPermission(userId, targetTags);
        }

        FileOrganizationLogic logic = groupResService.getFileOrgLogic(groupId);

        writeGroupPlacements(lease, groupId, entities,
                (resourceId, before) -> resolveGroupPlacement(before, null, targetTagId, logic));
        log.info("group resources mounted. affectedResources={} affectedResourceIds={} groupId={} tagCount={}",
                entities.size(),
                summarizeIds(entities.stream().map(ResourceItemEntity::getResourceId).toList()),
                groupId,
                targetTags.size());
        clientEventPublisher.publish(ClientEventType.GROUP_RESOURCE_SPACE_CHANGED, groupId,
                ClientEventMeta.ResourceSpaceChanged.builder()
                        .changeType(ResourceSpaceChangeType.RESOURCE_MOUNTED).resourceIds(resourceIds).targetTagId(targetTagId).build());
        for (ResourceItemEntity entity : entities) {
            eventPublisher.publishAclRecalculateEvent(entity.getResourceId(), "RESOURCE_TAGS_CHANGED");
        }
    }

    @Override
    public void unmountResourcesToGroup(Map<String, String> resourceSourceTagMap, String groupId, String userId, GroupRoleType groupRole) {
        outlineWriteGuard.run(groupId, lease -> unmountResourcesToGroupLocked(lease, resourceSourceTagMap, groupId));
    }

    private void unmountResourcesToGroupLocked(CourseOutlineWriteGuard.Lease lease,
                                               Map<String, String> resourceSourceTagMap, String groupId) {
        Map<String, String> sourceMap = cleanMap(resourceSourceTagMap);

        // 查找并检查Tag
        resourceService.findAndValidateTags(groupId, new ArrayList<>(new LinkedHashSet<>(sourceMap.values())));
        List<ResourceItemEntity> entities = findValidResourceEntities(new ArrayList<>(sourceMap.keySet()));

        writeGroupPlacements(lease, groupId, entities,
                (resourceId, before) -> resolveGroupPlacement(before, sourceMap.get(resourceId), null, null));
        log.info("group resources unmounted. affectedResources={} affectedResourceIds={} groupId={} tagCount={}",
                entities.size(),
                summarizeIds(entities.stream().map(ResourceItemEntity::getResourceId).toList()),
                groupId,
                sourceMap.size());
        clientEventPublisher.publish(ClientEventType.GROUP_RESOURCE_SPACE_CHANGED, groupId,
                ClientEventMeta.ResourceSpaceChanged.builder().changeType(ResourceSpaceChangeType.RESOURCE_UNMOUNTED)
                        .resourceIds(new ArrayList<>(sourceMap.keySet()))
                        .tagIds(new ArrayList<>(new LinkedHashSet<>(sourceMap.values()))).build());
        for (ResourceItemEntity entity : entities) {
            eventPublisher.publishAclRecalculateEvent(entity.getResourceId(), "RESOURCE_TAGS_CHANGED");
        }
    }

    @Override
    public void moveResourcesInGroup(Map<String, String> resourceSourceTagMap, String groupId, String userId, GroupRoleType groupRole, String targetTagId) {
        outlineWriteGuard.run(groupId, lease -> moveResourcesInGroupLocked(lease, resourceSourceTagMap, groupId, userId, groupRole, targetTagId));
    }

    private void moveResourcesInGroupLocked(CourseOutlineWriteGuard.Lease lease, Map<String, String> resourceSourceTagMap,
                                            String groupId, String userId, GroupRoleType groupRole, String targetTagId) {
        Map<String, String> sourceMap = cleanMap(resourceSourceTagMap);
        List<String> validateTagIds = new ArrayList<>(new LinkedHashSet<>(sourceMap.values()));
        validateTagIds.add(targetTagId);
        // 查找并检查Tag
        List<TagEntity> validTags = resourceService.findAndValidateTags(groupId, cleanIds(validateTagIds));
        Optional<TagEntity> targetTag = validTags.stream().filter(tag -> targetTagId.equals(tag.getTagId())).findFirst();
        assert targetTag.isPresent();

        List<ResourceItemEntity> entities = findValidResourceEntities(new ArrayList<>(sourceMap.keySet()));

        // 不是删除时需要检查挂载权限
        // 检查是否有权限挂载
        if (groupRole == null || groupRole == GroupRoleType.NOT_MEMBER) {
            throw new ServiceException(ResourceError.BIND_RESOURCE_TO_TAG_NODE_DENIED);
        }
        if (groupRole != GroupRoleType.ADMIN && groupRole != GroupRoleType.OWNER) {
            resourceService.checkGroupMemberTagMountPermission(userId, List.of(targetTag.get()));
        }

        FileOrganizationLogic logic = groupResService.getFileOrgLogic(groupId);
        writeGroupPlacements(lease, groupId, entities,
                (resourceId, before) -> resolveGroupPlacement(before, sourceMap.get(resourceId), targetTagId, logic));
        log.info("group resources moved. affectedResources={} affectedResourceIds={} groupId={} tagCount={}",
                entities.size(),
                summarizeIds(entities.stream().map(ResourceItemEntity::getResourceId).toList()),
                groupId,
                sourceMap.size());
        clientEventPublisher.publish(ClientEventType.GROUP_RESOURCE_SPACE_CHANGED, groupId,
                ClientEventMeta.ResourceSpaceChanged.builder().changeType(ResourceSpaceChangeType.RESOURCE_MOVED)
                        .resourceIds(new ArrayList<>(sourceMap.keySet()))
                        .tagIds(new ArrayList<>(new LinkedHashSet<>(sourceMap.values()))).targetTagId(targetTagId).build());
        for (ResourceItemEntity entity : entities) {
            eventPublisher.publishAclRecalculateEvent(entity.getResourceId(), "RESOURCE_TAGS_CHANGED");
        }
    }

    private void writePersonalTags(ResourceItemEntity resource, String groupId, List<String> before, List<String> after) {
        if (!resourceWrites.compareAndSetGroupTags(activeResource(resource.getResourceId()), groupId, before, after, null)) {
            throw new OptimisticLockingFailureException("personal resource tags changed");
        }
    }

    private record PlacementChange(String resourceId, List<String> before, List<String> after) {}

    private void writeGroupPlacements(CourseOutlineWriteGuard.Lease lease, String groupId,
                                      List<ResourceItemEntity> entities, BiFunction<String, List<String>, List<String>> resolve) {
        List<PlacementChange> changes = entities.stream().map(resource -> {
            List<String> before = groupTags(resource, groupId);
            List<String> after = resolve.apply(resource.getResourceId(), before == null ? List.of() : before);
            return new PlacementChange(resource.getResourceId(), before, after);
        }).toList();
        String marker = UUID.randomUUID().toString();
        for (PlacementChange change : changes) {
            if (change.before() == null && change.after().isEmpty()) continue;
            Query target = lease.beforeExpiry(activeResource(change.resourceId()));
            if (!resourceWrites.compareAndSetGroupTags(target, groupId, change.before(), change.after(), marker)) {
                lease.checkActive();
                throw new ServiceException(ResourceError.COURSE_OUTLINE_EDIT_CONFLICT);
            }
        }
    }

    private static Query activeResource(String resourceId) {
        return Query.query(Criteria.where("_id").is(resourceId).and("deletedAt").is(null));
    }

    private static List<String> groupTags(ResourceItemEntity resource, String groupId) {
        return resource.getGroupBinds().stream().filter(bind -> groupId.equals(bind.getGroupId()))
                .findFirst().map(GroupTagBind::getTagIds).orElse(null);
    }

    static List<String> resolveGroupPlacement(List<String> current, String source, String target, FileOrganizationLogic logic) {
        List<String> next = new ArrayList<>(current);
        int sourceIndex = source == null ? -1 : next.indexOf(source);
        if (source == null) {
            if (!next.contains(target)) next.add(target);
        } else if (target == null) {
            // 保留现有主标签解除挂载规则。
            if (sourceIndex == 0) next.clear();
            else next.remove(source);
        } else if (sourceIndex < 0) {
            throw new ServiceException(ResourceError.TAG_NODE_NOT_FOUND);
        } else if (!source.equals(target)) {
            if (next.contains(target)) next.remove(sourceIndex);
            else next.set(sourceIndex, target);
        }
        if (target != null && FileOrganizationLogic.FOLDER == logic && next.size() > 1) {
            throw new ServiceException(ResourceError.CANNOT_BIND_MULTIPLE_RESOURCE_TAGS_IN_FOLDER_MODE);
        }
        return List.copyOf(next);
    }

    private List<ResourceItemEntity> findValidResourceEntities(List<String> resourceIds) {
        resourceIds = cleanIds(resourceIds);
        List<ResourceItemEntity> entities = resourceItemRepository.findAllById(resourceIds);
        Set<String> foundResourceIds = entities.stream()
                .filter(entity -> entity.getDeletedAt() == null)
                .map(ResourceItemEntity::getResourceId)
                .collect(Collectors.toSet());
        if (foundResourceIds.size() != resourceIds.size() || !foundResourceIds.containsAll(resourceIds)) {
            throw new ServiceException(ResourceError.RESOURCE_NOT_FOUND);
        }
        return entities;
    }

    private List<String> cleanIds(List<String> ids) {
        if (ids == null || ids.isEmpty()) return Collections.emptyList();
        return ids.stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .collect(Collectors.toCollection(LinkedHashSet::new))
                .stream()
                .toList();
    }

    private Map<String, String> cleanMap(Map<String, String> source) {
        if (source == null || source.isEmpty()) return Collections.emptyMap();
        Map<String, String> result = source.entrySet().stream()
                .filter(entry -> StringUtils.hasText(entry.getKey()) && StringUtils.hasText(entry.getValue()))
                .collect(Collectors.toMap(
                        entry -> entry.getKey().trim(),
                        entry -> entry.getValue().trim(),
                        (first, second) -> second,
                        LinkedHashMap::new
                ));
        return result;
    }
}
