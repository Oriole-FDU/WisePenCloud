package com.oriole.wisepen.user.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.IdUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oriole.wisepen.common.core.domain.PageR;
import com.oriole.wisepen.common.core.domain.enums.GroupRoleType;
import com.oriole.wisepen.common.core.domain.enums.GroupType;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.system.api.domain.mq.ClientEventMeta;
import com.oriole.wisepen.system.api.enums.ClientEventType;
import com.oriole.wisepen.system.api.enums.GroupConfigChangeType;
import com.oriole.wisepen.user.api.domain.base.UserDisplayBase;
import com.oriole.wisepen.user.api.domain.dto.req.GroupAiBillingPolicyUpdateRequest;
import com.oriole.wisepen.user.api.domain.dto.req.GroupCreateRequest;
import com.oriole.wisepen.user.api.domain.dto.req.GroupDeleteRequest;
import com.oriole.wisepen.user.api.domain.dto.req.GroupMemberJoinRequest;
import com.oriole.wisepen.user.api.domain.dto.req.GroupUpdateRequest;
import com.oriole.wisepen.user.api.domain.dto.res.GroupDetailInfoResponse;
import com.oriole.wisepen.user.api.domain.dto.res.GroupItemInfoResponse;
import com.oriole.wisepen.user.api.enums.AiBillingPolicy;
import com.oriole.wisepen.user.api.enums.GroupRoleFilter;
import com.oriole.wisepen.user.api.enums.TokenTransferType;
import com.oriole.wisepen.user.domain.entity.GroupEntity;
import com.oriole.wisepen.user.domain.entity.GroupMemberEntity;
import com.oriole.wisepen.user.exception.UserError;
import com.oriole.wisepen.user.mapper.GroupMapper;
import com.oriole.wisepen.user.mapper.GroupMemberMapper;
import com.oriole.wisepen.user.mq.UserClientEventPublisher;
import com.oriole.wisepen.user.service.IDisplayService;
import com.oriole.wisepen.resource.feign.RemoteResourceService;
import com.oriole.wisepen.user.service.IGroupMemberService;
import com.oriole.wisepen.user.service.IGroupService;
import com.oriole.wisepen.user.service.IWalletService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.oriole.wisepen.common.core.domain.R;
import com.oriole.wisepen.user.api.domain.base.CourseOutlineMetadata;
import org.springframework.transaction.annotation.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class GroupServiceImpl implements IGroupService {

    private final GroupMapper groupMapper;
    private final ObjectMapper objectMapper;
    private final GroupMemberMapper groupMemberMapper;
    private final IGroupMemberService groupMemberService;
    private final IWalletService walletService;
    private final IDisplayService displayService;
    private final RemoteResourceService remoteResourceService;
    private final UserClientEventPublisher clientEventPublisher;

    @Override
    public void joinGroup(GroupMemberJoinRequest req, Long userId, Set<Long> userJoinedGroupIds) {
        LambdaQueryWrapper<GroupEntity> queryWrapper = new LambdaQueryWrapper<GroupEntity>()
                .eq(GroupEntity::getInviteCode, req.getInviteCode());
        GroupEntity group = groupMapper.selectOne(queryWrapper);
        if (group == null) {
            throw new ServiceException(UserError.GROUP_NOT_EXIST);
        }

        if (userJoinedGroupIds.contains(group.getGroupId())) {
            throw new ServiceException(UserError.GROUP_MEMBER_ALREADY_EXISTS);
        }

        groupMemberService.joinGroup(group.getGroupId(), userId, GroupRoleType.MEMBER);
    }

    @Override
    public Long createGroup(GroupCreateRequest req, Long userId) {
        ObjectNode meta = CourseOutlineMetadata.course(CourseOutlineMetadata.object(objectMapper, req.getGroupMetaInfo()));
        if (meta != null && meta.has(CourseOutlineMetadata.ROOT_ID)) {
            throw new ServiceException(UserError.GROUP_OUTLINE_ROOT_INVALID);
        }
        GroupEntity group = GroupEntity.builder()
                .ownerId(userId)
                .inviteCode(IdUtil.fastSimpleUUID().substring(0, 8))
                .tokenUsed(0)
                .tokenBalance(0)
                .aiBillingPolicy(AiBillingPolicy.REVIEW_REQUIRED)
                .build();

        BeanUtil.copyProperties(req, group, "ownerId", "inviteCode", "tokenUsed", "tokenBalance");
        groupMapper.insert(group);
        groupMemberService.joinGroup(group.getGroupId(), userId, GroupRoleType.OWNER);
        return group.getGroupId();
    }

    @Override
    @Transactional
    public void updateGroup(GroupUpdateRequest req) {
        GroupEntity current = groupMapper.lockById(req.getGroupId());
        if (current == null) throw new ServiceException(UserError.GROUP_NOT_EXIST);

        GroupType type = req.getGroupType() == null ? current.getGroupType() : req.getGroupType();
        String registered = CourseOutlineMetadata.registeredRootId(objectMapper, current);
        ObjectNode meta = CourseOutlineMetadata.object(objectMapper,
                req.getGroupMetaInfo() == null ? current.getGroupMetaInfo() : req.getGroupMetaInfo());
        ObjectNode course = CourseOutlineMetadata.course(meta);
        if (registered != null) {
            if (meta != null && meta.get("course") instanceof ObjectNode patch && !patch.has("schema")) {
                patch.put("schema", CourseOutlineMetadata.SCHEMA);
                course = patch;
            }
            if (req.getGroupMetaInfo() != null && meta != null && !meta.has("course")) {
                ObjectNode oldCourse = CourseOutlineMetadata.course(
                        CourseOutlineMetadata.object(objectMapper, current.getGroupMetaInfo()));
                meta.set("course", oldCourse);
                course = oldCourse;
            }
            if (type != GroupType.ADVANCED_GROUP || (req.getGroupMetaInfo() != null && course == null)
                    || (course != null && course.has(CourseOutlineMetadata.ROOT_ID)
                        && !registered.equals(CourseOutlineMetadata.rootId(course)))) {
                throw new ServiceException(UserError.GROUP_OUTLINE_ROOT_IMMUTABLE);
            }
            if (req.getGroupMetaInfo() != null && course != null) {
                course.put(CourseOutlineMetadata.ROOT_ID, registered);
                req.setGroupMetaInfo(meta.toString());
            }
        } else if (course != null && course.has(CourseOutlineMetadata.ROOT_ID)
                && (req.getGroupMetaInfo() != null || type == GroupType.ADVANCED_GROUP)) {
            String requested = CourseOutlineMetadata.rootId(course);
            if (type != GroupType.ADVANCED_GROUP || requested == null) {
                throw new ServiceException(UserError.GROUP_OUTLINE_ROOT_INVALID);
            }
            R<Void> reserved = remoteResourceService.reserveCourseOutlineRoot(req.getGroupId(), requested);
            if (reserved == null || !Integer.valueOf(200).equals(reserved.getCode())) {
                throw new ServiceException(UserError.GROUP_OUTLINE_ROOT_INVALID);
            }
        }

        GroupEntity group = BeanUtil.copyProperties(req, GroupEntity.class);
        group.setUpdateTime(LocalDateTime.now());
        int rows = groupMapper.updateById(group);
        if (rows == 0) {
            throw new ServiceException(UserError.GROUP_NOT_EXIST);
        }
        clientEventPublisher.publish(ClientEventType.GROUP_CONFIG_CHANGED, req.getGroupId().toString(),
                ClientEventMeta.GroupConfigChanged.builder().changeType(GroupConfigChangeType.GROUP_INFO).build());
    }

    @Override
    public void updateAiBillingPolicy(GroupAiBillingPolicyUpdateRequest req) {
        GroupEntity group = new GroupEntity();
        group.setGroupId(req.getGroupId());
        group.setAiBillingPolicy(req.getAiBillingPolicy());
        group.setUpdateTime(LocalDateTime.now());
        if (groupMapper.updateById(group) == 0) {
            throw new ServiceException(UserError.GROUP_NOT_EXIST);
        }
        clientEventPublisher.publish(ClientEventType.GROUP_CONFIG_CHANGED, req.getGroupId().toString(),
                ClientEventMeta.GroupConfigChanged.builder().changeType(GroupConfigChangeType.AI_BILLING_POLICY).build());
    }

    @Override
    public void deleteGroup(Long userId, GroupDeleteRequest req) {
        Long groupId = req.getGroupId();
        GroupEntity group = groupMapper.selectById(groupId);
        if (group == null) {
            throw new ServiceException(UserError.GROUP_NOT_EXIST);
        }
        if (group.getGroupType()==GroupType.ADVANCED_GROUP) {
            walletService.transferTokenBetweenGroupAndUser(userId, groupId, group.getTokenBalance(), TokenTransferType.USER_INFLOW);
        }
        groupMapper.deleteById(groupId);
        groupMemberService.removeAllGroupMembers(groupId);

        // 通知资源微服务删除该小组的 Tag 树与资源配置
        try {
            remoteResourceService.dissolveGroup(groupId);
        } catch (Exception e) {
            log.error("group dissolve notify failed. groupId={} dependency=resourceService", groupId, e);
        }
    }

    @Override
    public PageR<GroupItemInfoResponse> getGroupList(Long userId, GroupRoleFilter groupRoleFilter, GroupType groupType, int page, int size) {
        LambdaQueryWrapper<GroupMemberEntity> memberWrapper = new LambdaQueryWrapper<>();
        memberWrapper.eq(GroupMemberEntity::getUserId, userId)
                .select(GroupMemberEntity::getGroupId);
        if (groupRoleFilter == GroupRoleFilter.ALL) {
            memberWrapper.in(GroupMemberEntity::getRole, GroupRoleType.ADMIN, GroupRoleType.OWNER, GroupRoleType.MEMBER);
        } else if (groupRoleFilter == GroupRoleFilter.MANAGED) {
            memberWrapper.in(GroupMemberEntity::getRole, GroupRoleType.ADMIN, GroupRoleType.OWNER);
        } else {
            memberWrapper.in(GroupMemberEntity::getRole, GroupRoleType.MEMBER);
        }

        List<Long> groupIds = groupMemberMapper.selectList(memberWrapper).stream()
                .map(GroupMemberEntity::getGroupId)
                .collect(Collectors.toList());
        if (groupIds.isEmpty()) {
            return new PageR<>(0, page, size);
        }

        LambdaQueryWrapper<GroupEntity> groupWrapper = new LambdaQueryWrapper<GroupEntity>()
                .eq(groupType != null, GroupEntity::getGroupType, groupType)
                .in(GroupEntity::getGroupId, groupIds);
        Page<GroupEntity> resultPage = groupMapper.selectPage(new Page<>(page, size), groupWrapper);

        PageR<GroupItemInfoResponse> pageR = new PageR<>(resultPage.getTotal(), page, size);
        List<GroupEntity> groups = resultPage.getRecords();
        Set<Long> ownerIds = groups.stream().map(GroupEntity::getOwnerId).collect(Collectors.toSet());
        Map<Long, UserDisplayBase> ownerMap = displayService.getUserDisplayInfoByIds(ownerIds);

        List<GroupItemInfoResponse> responses = groups.stream().map(g -> {
            GroupItemInfoResponse resp = BeanUtil.copyProperties(g, GroupItemInfoResponse.class);
            resp.setOwnerInfo(ownerMap.get(g.getOwnerId()));
            return resp;
        }).collect(Collectors.toList());

        pageR.addAll(responses);
        return pageR;
    }

    public GroupEntity getGroupInfoById(Long groupId) {
        GroupEntity group = groupMapper.selectById(groupId);
        if (group == null) {
            throw new ServiceException(UserError.GROUP_NOT_EXIST);
        }
        return group;
    }

    @Override
    public GroupItemInfoResponse getGroupBaseInfoById(Long groupId) {
        GroupEntity group = getGroupInfoById(groupId);
        GroupItemInfoResponse resp = BeanUtil.copyProperties(group, GroupItemInfoResponse.class);
        resp.setOwnerInfo(displayService.getUserDisplayInfoByIds(Set.of(group.getOwnerId())).get(group.getOwnerId()));
        return resp;
    }

    @Override
    public GroupDetailInfoResponse getGroupDetailInfoById(Long groupId) {
        GroupEntity group = getGroupInfoById(groupId);
        GroupDetailInfoResponse resp = BeanUtil.copyProperties(group, GroupDetailInfoResponse.class);
        if (resp.getAiBillingPolicy() == null) {
            resp.setAiBillingPolicy(AiBillingPolicy.REVIEW_REQUIRED);
        }
        resp.setOwnerInfo(displayService.getUserDisplayInfoByIds(Set.of(group.getOwnerId())).get(group.getOwnerId()));
        return resp;
    }
}
