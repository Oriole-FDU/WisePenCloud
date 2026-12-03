package com.oriole.wisepen.user.service.impl;

import cn.hutool.crypto.digest.DigestUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.oriole.wisepen.common.core.domain.R;
import com.oriole.wisepen.common.core.domain.enums.GroupType;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.resource.feign.RemoteResourceService;
import com.oriole.wisepen.user.api.domain.base.CourseOutlineMetadata;
import com.oriole.wisepen.user.api.domain.dto.req.CourseCreateRequest;
import com.oriole.wisepen.user.api.domain.dto.req.GroupCreateRequest;
import com.oriole.wisepen.user.api.domain.dto.req.GroupUpdateRequest;
import com.oriole.wisepen.user.domain.entity.GroupEntity;
import com.oriole.wisepen.user.exception.UserError;
import com.oriole.wisepen.user.mapper.CourseCreationMapper;
import com.oriole.wisepen.user.mapper.GroupMapper;
import com.oriole.wisepen.user.service.IGroupService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class CourseCreationService {
    private final TransactionTemplate transaction;
    private final CourseCreationMapper courseCreationMapper;
    private final GroupMapper groupMapper;
    private final IGroupService groupService;
    private final RemoteResourceService remoteResourceService;
    private final ObjectMapper objectMapper;

    public Long create(CourseCreateRequest request, Long userId) {
        String fingerprint = DigestUtil.sha256Hex(objectMapper.valueToTree(request).toString());
        String requestId = request.requestId();
        transaction.executeWithoutResult(status -> {
            // 请求进度、小组以及创建者成员关系在同一事务提交。
            courseCreationMapper.claim(userId, requestId, fingerprint);
            CourseCreationMapper.Progress progress = courseCreationMapper.lock(userId, requestId);
            if (!fingerprint.equals(progress.fingerprint())) {
                throw new ServiceException(UserError.COURSE_CREATE_REQUEST_CONFLICT);
            }
            if (progress.groupId() != null) return;
            GroupCreateRequest group = new GroupCreateRequest();
            group.setGroupName(request.groupName());
            group.setGroupDesc(request.groupDesc());
            group.setGroupType(GroupType.ADVANCED_GROUP);
            ObjectNode metadata = objectMapper.createObjectNode();
            ObjectNode course = metadata.putObject("course")
                    .put("schema", CourseOutlineMetadata.SCHEMA)
                    .put("term", request.term());
            if (StringUtils.hasText(request.category())) course.put("category", request.category());
            group.setGroupMetaInfo(metadata.toString());
            Long groupId = groupService.createGroup(group, userId);
            courseCreationMapper.saveProgress(userId, requestId, groupId, false);
        });

        return transaction.execute(status -> {
            CourseCreationMapper.Progress progress = courseCreationMapper.lock(userId, requestId);
            Long groupId = progress.groupId();
            if (progress.completed()) return groupId;

            GroupEntity group = groupMapper.lockById(groupId);
            if (group == null) throw new ServiceException(UserError.GROUP_NOT_EXIST);
            ObjectNode metadata = CourseOutlineMetadata.object(objectMapper, group.getGroupMetaInfo());
            ObjectNode course = CourseOutlineMetadata.course(metadata);
            if (group.getGroupType() != GroupType.ADVANCED_GROUP || course == null) {
                throw new ServiceException(UserError.GROUP_OUTLINE_ROOT_INVALID);
            }
            String rootId = CourseOutlineMetadata.rootId(course);
            if (rootId == null) {
                R<String> root = remoteResourceService.ensureCourseOutlineRoot(groupId, userId);
                if (root == null || !Integer.valueOf(200).equals(root.getCode()) || !StringUtils.hasText(root.getData())) {
                    throw new ServiceException(UserError.GROUP_OUTLINE_ROOT_INVALID);
                }
                course.put(CourseOutlineMetadata.ROOT_ID, root.getData());
                GroupUpdateRequest registration = new GroupUpdateRequest();
                registration.setGroupId(groupId);
                registration.setGroupMetaInfo(metadata.toString());
                groupService.updateGroup(registration);
            }
            courseCreationMapper.saveProgress(userId, requestId, groupId, true);
            return groupId;
        });
    }
}
