package com.oriole.wisepen.system.service.event;

import com.oriole.wisepen.system.api.domain.dto.res.ClientEventConnectedResponse;
import com.oriole.wisepen.system.api.domain.mq.ClientStateChangedMessage;
import com.oriole.wisepen.system.api.enums.ClientEventChannelType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import static com.oriole.wisepen.system.api.constant.ClientEventChannelConstants.ALL_USERS;

/**
 * 当前 system 实例持有的 SSE 连接注册表
 *
 * <p>{@link SseEmitter} 只能由创建它的 JVM 实例使用
 * Kafka 事件和资源订阅命令先经 Redis 广播，再由真正持有连接的实例在本注册表中完成路由</p>
 */
@Component
public class ClientEventConnectionRegistry {

    /** connectionId -> 本实例连接
     * 连接断开后必须及时移除，避免长期持有响应对象
     */
    private final ConcurrentMap<String, Connection> connections = new ConcurrentHashMap<>();

    /**
     * 建立连接时自动订阅当前 USER 及认证上下文中已有的 GROUP
     * RESOURCE 不在这里自动加入，由前端进入具体资源页面后经鉴权动态订阅
     */
    public Connection register(Long userId, Set<Long> groupIds) {
        String connectionId = UUID.randomUUID().toString();
        SseEmitter emitter = new SseEmitter(0L);
        Connection connection = new Connection(connectionId, userId.toString(), emitter);
        connection.channels.add(channel(ClientEventChannelType.USER, userId.toString()));
        connection.channels.add(channel(ClientEventChannelType.USER, ALL_USERS));
        groupIds.forEach(groupId -> connection.channels.add(channel(ClientEventChannelType.GROUP, groupId.toString())));
        connections.put(connectionId, connection);

        emitter.onCompletion(() -> remove(connectionId));
        emitter.onTimeout(() -> remove(connectionId));
        emitter.onError(error -> remove(connectionId));
        try {
            emitter.send(SseEmitter.event()
                    .name("connected")
                    .reconnectTime(3000L)
                    .data(new ClientEventConnectedResponse(connectionId, Instant.now())));
        } catch (IOException e) {
            remove(connectionId);
            throw new UncheckedIOException(e);
        } catch (IllegalStateException e) {
            remove(connectionId);
            throw e;
        }
        return connection;
    }

    /** 新增资源订阅 */
    public void addResourceSubscription(String connectionId, String userId, String resourceId) {
        Connection connection = connections.get(connectionId);
        // 资源订阅命令会广播到所有 system 实例，只有 connectionId 位于本实例且归属用户一致时才应用
        if (connection != null && connection.userId.equals(userId)) { // userId 校验用于阻止其他用户拿到 connectionId 后修改该连接的订阅
            connection.channels.add(channel(ClientEventChannelType.RESOURCE, resourceId));
        }
    }

    /** 取消资源订阅 */
    public void removeResourceSubscription(String connectionId, String userId, String resourceId) {
        Connection connection = connections.get(connectionId);
        if (connection != null && connection.userId.equals(userId)) {
            connection.channels.remove(channel(ClientEventChannelType.RESOURCE, resourceId));
        }
    }

    /** 用户加入小组后，为该用户当前在线的所有标签页和设备补充 GROUP 订阅 */
    public void addGroupSubscription(String userId, String groupId) {
        connections.values().stream()
                .filter(connection -> connection.userId.equals(userId))
                .forEach(connection -> connection.channels.add(channel(ClientEventChannelType.GROUP, groupId)));
    }

    /** 用户离开或被移出小组后，从该用户全部在线连接移除 GROUP 订阅 */
    public void removeGroupSubscription(String userId, String groupId) {
        connections.values().stream()
                .filter(connection -> connection.userId.equals(userId))
                .forEach(connection -> connection.channels.remove(channel(ClientEventChannelType.GROUP, groupId)));
    }

    /**
     * 将事件发送给本实例中订阅了目标频道的全部连接
     * SSE 是状态失效提示而非可靠消息，因此在发送失败时可直接清理坏连接
     */
    public void send(ClientStateChangedMessage event) {
        String targetChannel = channel(event.getChannelType(), event.getChannelId());
        connections.values().forEach(connection -> {
            if (connection.channels.contains(targetChannel)) {
                try {
                    connection.emitter.send(SseEmitter.event()
                            .id(event.getEventId())
                            .name("state-change")
                            .data(event));
                } catch (IOException | IllegalStateException e) {
                    remove(connection.connectionId);
                }
            }
        });
    }

    /** 定期发送 SSE comment，避免网关或代理把空闲长连接提前关闭 */
    @Scheduled(fixedDelayString = "${wisepen.client-events.heartbeat-ms:20000}")
    public void heartbeat() {
        connections.values().forEach(connection -> {
            try {
                connection.emitter.send(SseEmitter.event().comment("heartbeat"));
            } catch (IOException | IllegalStateException e) {
                remove(connection.connectionId);
            }
        });
    }

    private void remove(String connectionId) {
        connections.remove(connectionId);
    }

    private static String channel(ClientEventChannelType type, String id) {
        return type.name() + ":" + id;
    }

    /** 单条连接及其订阅集合 */
    public static final class Connection {
        private final String connectionId;
        private final String userId;
        private final SseEmitter emitter;
        // channels 使用并发 Set 以支持事件分发与订阅变更并行发生
        private final Set<String> channels = ConcurrentHashMap.newKeySet();

        private Connection(String connectionId, String userId, SseEmitter emitter) {
            this.connectionId = connectionId;
            this.userId = userId;
            this.emitter = emitter;
        }

        public SseEmitter getEmitter() {
            return emitter;
        }
    }
}
