package com.oriole.wisepen.resource.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.resource.domain.GroupTagBind;
import com.oriole.wisepen.resource.domain.dto.req.CourseOutlineEditRequest;
import com.oriole.wisepen.resource.domain.entity.ResourceItemEntity;
import com.oriole.wisepen.resource.domain.entity.TagEntity;
import com.oriole.wisepen.resource.enums.FileOrganizationLogic;
import com.oriole.wisepen.resource.exception.ResourceError;
import com.oriole.wisepen.resource.mq.IResourceEventPublisher;
import com.oriole.wisepen.resource.mq.ResourceClientEventPublisher;
import com.oriole.wisepen.resource.repository.CustomResourceItemRepository;
import com.oriole.wisepen.resource.repository.ResourceItemRepository;
import com.oriole.wisepen.resource.repository.TagRepository;
import com.oriole.wisepen.resource.service.IGroupResService;
import com.oriole.wisepen.system.api.domain.mq.ClientEventMeta;
import com.oriole.wisepen.system.api.enums.ClientEventType;
import com.oriole.wisepen.system.api.enums.ResourceSpaceChangeType;
import com.oriole.wisepen.user.api.domain.base.CourseOutlineMetadata;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.oriole.wisepen.resource.exception.ResourceError.COURSE_OUTLINE_EDIT_CONFLICT;
import static com.oriole.wisepen.resource.exception.ResourceError.COURSE_OUTLINE_EDIT_INVALID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CourseOutlineEditService {
    private static final String REQUESTS = "course_outline_edit_request";
    private static final String BIND_MARKER = "lastCourseOutlineEdits.";
    private static final String ORDER_MARKER = "lastCourseOutlineEdit";

    private final CourseOutlineWriteGuard guard;
    private final TagRepository tagRepository;
    private final ResourceItemRepository resourceRepository;
    private final CustomResourceItemRepository resourceWrites;
    private final IGroupResService groupResService;
    private final IResourceEventPublisher eventPublisher;
    private final ResourceClientEventPublisher clientEvents;
    private final MongoTemplate mongoTemplate;
    private final ObjectMapper objectMapper;

    private record Journal(@Id String id, CourseOutlineEditRequest request, Map<String, String> bindingMarkers,
                           Map<String, String> orderMarkers, boolean completed, boolean conflicted) {
    }

    public Map<String, List<String>> readBindings(String groupId, List<String> resourceIds, String operatorId) {
        Set<String> ids = new LinkedHashSet<>(resourceIds);
        Map<String, List<String>> bindings = new LinkedHashMap<>();
        Map<String, ResourceItemEntity> found = resources(ids);
        if (found.size() != ids.size()) throw new ServiceException(ResourceError.RESOURCE_NOT_FOUND);
        for (ResourceItemEntity entity : found.values()) {
            List<String> tags = tagsInGroup(entity, groupId);
            if (tags.isEmpty() && !operatorId.equals(entity.getOwnerId())) {
                throw new ServiceException(ResourceError.RESOURCE_PERMISSION_DENIED);
            }
            bindings.put(entity.getResourceId(), tags);
        }
        return bindings;
    }

    public void edit(CourseOutlineEditRequest request, String operatorId) {
        guard.run(request.groupId(), lease -> editLocked(lease, request, operatorId + ":" + request.requestId()));
    }

    private void editLocked(CourseOutlineWriteGuard.Lease lease, CourseOutlineEditRequest request, String id) {
        String groupId = request.groupId();
        Journal previous = mongoTemplate.findById(id, Journal.class, REQUESTS);
        if (previous != null) {
            if (previous.conflicted() || !previous.request().equals(request)) {
                throw new ServiceException(COURSE_OUTLINE_EDIT_CONFLICT);
            }
            if (previous.completed()) return;
        }

        String rootId = guard.registeredRootId(groupId);
        TagEntity root = rootId == null ? null : tagRepository.findByGroupIdAndTagId(groupId, rootId).orElse(null);
        if (root == null) throw new ServiceException(COURSE_OUTLINE_EDIT_INVALID);

        Set<String> sectionIds = new LinkedHashSet<>();
        Set<String> resourceIds = new LinkedHashSet<>();
        for (CourseOutlineEditRequest.Placement placement : request.placements()) {
            if (!resourceIds.add(placement.resourceId())
                    || (placement.sourceTagId() == null && placement.targetTagId() == null)) {
                throw new ServiceException(COURSE_OUTLINE_EDIT_INVALID);
            }
            if (placement.sourceTagId() != null) sectionIds.add(placement.sourceTagId());
            if (placement.targetTagId() != null) sectionIds.add(placement.targetTagId());
        }
        Set<String> orderIds = request.orders().stream().map(CourseOutlineEditRequest.Order::tagId)
                .collect(Collectors.toSet());
        if (!sectionIds.equals(orderIds) || orderIds.size() != request.orders().size()) {
            throw new ServiceException(COURSE_OUTLINE_EDIT_INVALID);
        }

        Map<String, TagEntity> sections = tagRepository.findByGroupIdAndTagIdIn(groupId, new ArrayList<>(sectionIds))
                .stream().collect(Collectors.toMap(TagEntity::getTagId, Function.identity()));
        if (sections.size() != sectionIds.size() || sections.values().stream().anyMatch(
                tag -> tag.getAncestors() == null || !tag.getAncestors().contains(rootId))) {
            throw preflightFailure(lease, previous, COURSE_OUTLINE_EDIT_INVALID);
        }
        Map<String, ResourceItemEntity> resources = resources(resourceIds);
        if (resources.size() != resourceIds.size()) {
            throw preflightFailure(lease, previous, ResourceError.RESOURCE_NOT_FOUND);
        }
        FileOrganizationLogic logic = groupResService.getFileOrgLogic(groupId);
        Map<String, List<String>> resultingBindings = new LinkedHashMap<>();
        Map<String, String> bindingMarkers = new LinkedHashMap<>();
        Map<String, String> orderMarkers = new LinkedHashMap<>();

        boolean journalSaved = previous != null;
        try {
            // 先确认整份请求。已写步骤必须带有本次请求的标记，不能把别人写成相同值当作已完成。
            for (CourseOutlineEditRequest.Placement placement : request.placements()) {
                ResourceItemEntity resource = resources.get(placement.resourceId());
                List<String> expected = placement.expectedTagIds();
                if (placement.sourceTagId() != null && !expected.contains(placement.sourceTagId())) {
                    throw new ServiceException(COURSE_OUTLINE_EDIT_CONFLICT);
                }
                List<String> desired = ResourcePlacementServiceImpl.resolveGroupPlacement(
                        expected, placement.sourceTagId(), placement.targetTagId(), logic);
                List<String> current = tagsInGroup(resource, groupId);
                String marker = bindingMarker(resource, groupId);
                bindingMarkers.put(placement.resourceId(), marker);
                String beforeMarker = previous == null ? marker : previous.bindingMarkers().get(placement.resourceId());
                checkStep(id, marker, beforeMarker, current, expected, desired);
                resultingBindings.put(placement.resourceId(), desired);
            }
            for (CourseOutlineEditRequest.Order order : request.orders()) {
                TagEntity section = sections.get(order.tagId());
                if (new HashSet<>(order.orderedResourceIds()).size() != order.orderedResourceIds().size()) {
                    throw new ServiceException(COURSE_OUTLINE_EDIT_INVALID);
                }
                String marker = section.getLastCourseOutlineEdit();
                orderMarkers.put(order.tagId(), marker);
                String beforeMarker = previous == null ? marker : previous.orderMarkers().get(order.tagId());
                checkStep(id, marker, beforeMarker, CourseResourceOrder.read(objectMapper, section.getTagMetaInfo()),
                        order.expectedResourceIds(), order.orderedResourceIds());
            }

            if (previous == null) {
                lease.checkActive();
                mongoTemplate.insert(new Journal(id, request, bindingMarkers, orderMarkers, false, false), REQUESTS);
                journalSaved = true;
            }
            for (CourseOutlineEditRequest.Placement placement : request.placements()) {
                ResourceItemEntity resource = resources.get(placement.resourceId());
                List<String> desired = resultingBindings.get(placement.resourceId());
                if (placement.expectedTagIds().equals(desired)) continue;
                if (!tagsInGroup(resource, groupId).equals(desired)) {
                    writeBinding(lease, id, groupId, resource, placement.expectedTagIds(), desired);
                }
                eventPublisher.publishAclRecalculateEvent(placement.resourceId(), "RESOURCE_TAGS_CHANGED");
                ResourceSpaceChangeType change = placement.sourceTagId() == null
                        ? ResourceSpaceChangeType.RESOURCE_MOUNTED : placement.targetTagId() == null
                        ? ResourceSpaceChangeType.RESOURCE_UNMOUNTED : ResourceSpaceChangeType.RESOURCE_MOVED;
                clientEvents.publish(ClientEventType.GROUP_RESOURCE_SPACE_CHANGED, groupId,
                        ClientEventMeta.ResourceSpaceChanged.builder().changeType(change)
                                .resourceIds(List.of(placement.resourceId())).targetTagId(placement.targetTagId()).build());
            }
            // 个人回收站与资源删除会跨小组生效。保存顺序前确认挂载仍是刚写入的结果。
            verifyBindings(id, groupId, request.placements(), resultingBindings, bindingMarkers);
            try {
                for (CourseOutlineEditRequest.Order order : request.orders()) {
                    writeOrder(lease, id, sections.get(order.tagId()), order);
                }
            } catch (DataAccessException e) {
                log.warn("course outline order save failed. groupId={} requestId={}", groupId, request.requestId(), e);
                throw new ServiceException(ResourceError.COURSE_OUTLINE_SORT_PENDING);
            }
            if (mongoTemplate.updateFirst(lease.beforeExpiry(journalQuery(id)), new Update().set("completed", true),
                    Journal.class, REQUESTS).getMatchedCount() != 1) {
                throw new ServiceException(ResourceError.COURSE_OUTLINE_WRITE_BUSY);
            }
        } catch (DuplicateKeyException e) {
            throw new ServiceException(COURSE_OUTLINE_EDIT_CONFLICT);
        } catch (ServiceException e) {
            if (journalSaved && e.getErrorResult() == COURSE_OUTLINE_EDIT_CONFLICT) {
                markConflicted(lease, id);
            }
            throw e;
        }
    }

    private void markConflicted(CourseOutlineWriteGuard.Lease lease, String id) {
        if (mongoTemplate.updateFirst(lease.beforeExpiry(journalQuery(id)), new Update().set("conflicted", true),
                Journal.class, REQUESTS).getMatchedCount() != 1) {
            throw new ServiceException(ResourceError.COURSE_OUTLINE_WRITE_BUSY);
        }
    }

    private ServiceException preflightFailure(CourseOutlineWriteGuard.Lease lease, Journal previous,
                                              ResourceError initialError) {
        if (previous == null) return new ServiceException(initialError);
        markConflicted(lease, previous.id());
        return new ServiceException(COURSE_OUTLINE_EDIT_CONFLICT);
    }

    private void writeBinding(CourseOutlineWriteGuard.Lease lease, String id, String groupId,
                              ResourceItemEntity resource, List<String> expected, List<String> desired) {
        Query target = lease.beforeExpiry(Query.query(Criteria.where("_id").is(resource.getResourceId()).and("deletedAt").is(null)
                .and(BIND_MARKER + groupId).is(bindingMarker(resource, groupId))));
        boolean hasBind = resource.getGroupBinds().stream().anyMatch(bind -> groupId.equals(bind.getGroupId()));
        if (!resourceWrites.compareAndSetGroupTags(target, groupId, hasBind ? expected : null, desired, id)) {
            lease.checkActive();
            throw new ServiceException(COURSE_OUTLINE_EDIT_CONFLICT);
        }
    }

    private void verifyBindings(String id, String groupId, List<CourseOutlineEditRequest.Placement> placements,
                                Map<String, List<String>> resultingBindings, Map<String, String> beforeMarkers) {
        Map<String, ResourceItemEntity> current = resources(resultingBindings.keySet());
        for (CourseOutlineEditRequest.Placement placement : placements) {
            String resourceId = placement.resourceId();
            ResourceItemEntity resource = current.get(resourceId);
            List<String> desired = resultingBindings.get(resourceId);
            String marker = placement.expectedTagIds().equals(desired) ? beforeMarkers.get(resourceId) : id;
            if (resource == null || !desired.equals(tagsInGroup(resource, groupId))
                    || !Objects.equals(marker, bindingMarker(resource, groupId))) {
                throw new ServiceException(COURSE_OUTLINE_EDIT_CONFLICT);
            }
        }
    }

    private void writeOrder(CourseOutlineWriteGuard.Lease lease, String id, TagEntity section, CourseOutlineEditRequest.Order order) {
        if (id.equals(section.getLastCourseOutlineEdit()) || order.expectedResourceIds().equals(order.orderedResourceIds())) return;
        ObjectNode metadata = CourseOutlineMetadata.object(objectMapper, section.getTagMetaInfo());
        if (metadata == null) metadata = objectMapper.createObjectNode();
        if (!metadata.has("schema")) metadata.put("schema", "wisepen.tag-meta.v1");
        metadata.set("resourceOrder", objectMapper.valueToTree(order.orderedResourceIds()));
        Query query = Query.query(Criteria.where("_id").is(section.getTagId())
                .and("groupId").is(section.getGroupId()).and("tagMetaInfo").is(section.getTagMetaInfo())
                .and(ORDER_MARKER).is(section.getLastCourseOutlineEdit()));
        Update update = new Update().set("tagMetaInfo", metadata.toString()).set(ORDER_MARKER, id)
                .set("updateTime", LocalDateTime.now());
        if (mongoTemplate.updateFirst(lease.beforeExpiry(query), update, TagEntity.class).getMatchedCount() != 1) {
            lease.checkActive();
            throw new ServiceException(COURSE_OUTLINE_EDIT_CONFLICT);
        }
        clientEvents.publish(ClientEventType.GROUP_RESOURCE_SPACE_CHANGED, section.getGroupId(),
                ClientEventMeta.ResourceSpaceChanged.builder().changeType(ResourceSpaceChangeType.TAG_UPDATED)
                        .tagIds(List.of(section.getTagId())).build());
    }

    private Map<String, ResourceItemEntity> resources(Set<String> ids) {
        return resourceRepository.findAllById(ids).stream()
                .filter(entity -> entity.getDeletedAt() == null)
                .collect(Collectors.toMap(ResourceItemEntity::getResourceId, Function.identity()));
    }

    private static List<String> tagsInGroup(ResourceItemEntity resource, String groupId) {
        return resource.getGroupBinds().stream().filter(bind -> groupId.equals(bind.getGroupId()))
                .findFirst().map(GroupTagBind::getTagIds).orElseGet(List::of);
    }

    private static String bindingMarker(ResourceItemEntity resource, String groupId) {
        return resource.getLastCourseOutlineEdits() == null ? null : resource.getLastCourseOutlineEdits().get(groupId);
    }

    private static void checkStep(String id, String marker, String beforeMarker, List<String> current,
                                  List<String> expected, List<String> desired) {
        boolean applied = id.equals(marker);
        if (!current.equals(applied ? desired : expected) || (!applied && !Objects.equals(marker, beforeMarker))) {
            throw new ServiceException(COURSE_OUTLINE_EDIT_CONFLICT);
        }
    }

    private static Query journalQuery(String id) {
        return Query.query(Criteria.where("_id").is(id));
    }
}
