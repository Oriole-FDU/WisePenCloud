package com.oriole.wisepen.system.controller;

import com.oriole.wisepen.common.core.context.SecurityContextHolder;
import com.oriole.wisepen.common.core.domain.R;
import com.oriole.wisepen.common.core.domain.enums.GroupRoleType;
import com.oriole.wisepen.common.security.annotation.CheckLogin;
import com.oriole.wisepen.common.security.annotation.CheckRole;
import com.oriole.wisepen.system.api.domain.dto.req.ResourceSubscriptionRequest;
import com.oriole.wisepen.system.service.event.ClientEventConnectionRegistry;
import com.oriole.wisepen.system.service.event.ClientEventSubscriptionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import java.util.Map;

@Tag(name = "客户端事件", description = "用户、群组与资源状态变化的 SSE 通知")
@RestController
@RequestMapping("/system/clientEvent")
@RequiredArgsConstructor
@CheckLogin
public class ClientEventController {

    private final ClientEventConnectionRegistry connectionRegistry;
    private final ClientEventSubscriptionService subscriptionService;

    @Operation(
            summary = "建立客户端事件连接",
            description = """
                    - 用途：建立当前用户的 SSE 长连接，接收 USER 和已加入 GROUP 的状态失效事件。
                    - 请求：无业务请求体，用户身份来自当前认证上下文。
                    - 约束：当前用户必须已登录。
                    - 处理：创建连接并登记 USER、GROUP 订阅；连接断开、超时或发送失败时自动清理。
                    - 失败：未登录 -> PermissionError.NOT_LOGIN。
                    - 响应：返回 text/event-stream；连接成功时发送 connectionId，后续发送 state-change 事件。
                    """
    )
    @GetMapping(value = "/getEventStream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter getEventStream(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        Map<Long, GroupRoleType> groupRoles = SecurityContextHolder.getGroupRoleMap();
        return connectionRegistry.register(SecurityContextHolder.getUserId(), groupRoles.keySet()).getEmitter();
    }

    @Operation(
            summary = "订阅资源事件",
            description = """
                    - 用途：为当前 SSE 连接增加指定资源的状态变化订阅。
                    - 请求：connectionId 与 resourceId 指定连接和资源。
                    - 约束：当前用户必须拥有目标资源 VIEW 权限；只有属于当前用户的 connectionId 会应用订阅命令。
                    - 处理：通过资源服务校验权限后向 SSE 连接所在实例发送 RESOURCE 订阅命令。
                    - 失败：资源不可查看 -> PermissionError.PERMISSION_DENIED。
                    - 响应：成功时返回空结果。
                    """
    )
    @CheckRole
    @PostMapping("/subscribeResource")
    public R<Void> subscribeResource(@Valid @RequestBody ResourceSubscriptionRequest request) {
        Long userId = SecurityContextHolder.getUserId();
        subscriptionService.subscribeResource(
                request.getConnectionId(), request.getResourceId(), userId, SecurityContextHolder.getGroupRoleMap());
        return R.ok();
    }

    @Operation(
            summary = "取消资源事件订阅",
            description = """
                    - 用途：移除当前 SSE 连接对指定资源的状态变化订阅。
                    - 请求：connectionId 与 resourceId 指定连接和资源。
                    - 约束：只有属于当前用户的 connectionId 会应用取消命令。
                    - 处理：向 SSE 连接所在实例发送取消命令；连接断开时服务端也会统一清理。
                    - 失败：无明确业务失败点。
                    - 响应：成功时返回空结果。
                    """
    )
    @PostMapping("/unsubscribeResource")
    public R<Void> unsubscribeResource(@Valid @RequestBody ResourceSubscriptionRequest request) {
        Long userId = SecurityContextHolder.getUserId();
        subscriptionService.unsubscribeResource(request.getConnectionId(), request.getResourceId(), userId);
        return R.ok();
    }
}
