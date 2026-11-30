package com.oriole.wisepen.system.service.event;

import com.oriole.wisepen.common.core.domain.enums.GroupRoleType;
import com.oriole.wisepen.common.security.exception.PermissionError;
import com.oriole.wisepen.common.security.exception.PermissionException;
import com.oriole.wisepen.resource.domain.dto.ResourceCheckPermissionReqDTO;
import com.oriole.wisepen.resource.domain.dto.ResourceCheckPermissionResDTO;
import com.oriole.wisepen.resource.enums.ResourceAction;
import com.oriole.wisepen.resource.feign.RemoteResourceService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class ClientEventSubscriptionService {

    private final RemoteResourceService remoteResourceService;
    private final ClientEventRedisBus redisBus;

    public void subscribeResource(
            String connectionId,
            String resourceId,
            Long userId,
            Map<Long, GroupRoleType> groupRoles
    ) {
        ResourceCheckPermissionResDTO permission = remoteResourceService.checkResPermission(
                ResourceCheckPermissionReqDTO.builder()
                        .resourceId(resourceId)
                        .userId(userId)
                        .groupRoles(groupRoles)
                        .build()
        ).getData();
        if (permission == null || permission.getAllowedActions() == null
                || !permission.getAllowedActions().contains(ResourceAction.VIEW)) {
            throw new PermissionException(PermissionError.PERMISSION_DENIED);
        }
        redisBus.subscribeResource(connectionId, userId.toString(), resourceId);
    }

    public void unsubscribeResource(String connectionId, String resourceId, Long userId) {
        redisBus.unsubscribeResource(connectionId, userId.toString(), resourceId);
    }
}
