package com.oriole.wisepen.system.service.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oriole.wisepen.system.api.domain.mq.ClientEventMeta;
import com.oriole.wisepen.system.api.domain.mq.ClientStateChangedMessage;
import com.oriole.wisepen.system.api.enums.ClientEventType;
import com.oriole.wisepen.system.api.enums.MembershipChangeType;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * system-service 实例之间的客户端事件广播总线
 *
 * <p>Kafka Consumer Group 只会把一条业务事件交给其中一个 system 实例，但目标 SSE 连接
 * 可能位于另一实例；因此消费实例先把事件发布到 Redis Pub/Sub，再由所有实例查询各自的
 * {@link ClientEventConnectionRegistry}。资源订阅和取消命令也走同一通道，避免 HTTP 请求与
 * SSE 长连接落在不同实例时无法修改订阅。</p>
 *
 * <p>Redis Pub/Sub 不保存历史消息，这符合 SSE 仅用于提示缓存失效的定位；客户端重连后
 * 仍需重新订阅当前资源并查询权威状态</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClientEventRedisBus {

    /** 仅供 system 实例内部使用的 Redis Pub/Sub channel */
    public static final String CHANNEL = "wisepen:system:client-state-events";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public void publishEvent(ClientStateChangedMessage event) {
        ClientEventRedisEnvelope envelope = new ClientEventRedisEnvelope();
        envelope.setAction("EVENT");
        envelope.setEvent(event);
        publish(envelope);
    }

    public void subscribeResource(String connectionId, String userId, String resourceId) {
        ClientEventRedisEnvelope envelope = new ClientEventRedisEnvelope();
        envelope.setAction("SUBSCRIBE_RESOURCE");
        envelope.setConnectionId(connectionId);
        envelope.setUserId(userId);
        envelope.setResourceId(resourceId);
        publish(envelope);
    }

    public void unsubscribeResource(String connectionId, String userId, String resourceId) {
        ClientEventRedisEnvelope envelope = new ClientEventRedisEnvelope();
        envelope.setAction("UNSUBSCRIBE_RESOURCE");
        envelope.setConnectionId(connectionId);
        envelope.setUserId(userId);
        envelope.setResourceId(resourceId);
        publish(envelope);
    }

    /**
     * 处理 Redis 广播
     * 每个 system 实例都会收到消息，但订阅命令只会在持有目标连接的实例生效
     */
    public void handleMessage(String payload, ClientEventConnectionRegistry registry) {
        try {
            ClientEventRedisEnvelope envelope = objectMapper.readValue(payload, ClientEventRedisEnvelope.class);
            switch (envelope.getAction()) {
                case "EVENT" -> dispatchEvent(envelope.getEvent(), registry);
                case "SUBSCRIBE_RESOURCE" -> registry.addResourceSubscription(
                        envelope.getConnectionId(), envelope.getUserId(), envelope.getResourceId());
                case "UNSUBSCRIBE_RESOURCE" -> registry.removeResourceSubscription(
                        envelope.getConnectionId(), envelope.getUserId(), envelope.getResourceId());
                default -> log.warn("client event command ignored. action={}", envelope.getAction());
            }
        } catch (Exception e) {
            log.error("client event redis message handling failed.", e);
        }
    }

    private void dispatchEvent(ClientStateChangedMessage event, ClientEventConnectionRegistry registry) {
        // GROUP 订阅来自连接建立时的认证快照，成员关系变化后需要同步修正现有长连接
        if (event.getEventType() == ClientEventType.USER_GROUP_MEMBERSHIP_CHANGED && event.getMeta() != null) {
            ClientEventMeta.UserGroupMembershipChanged meta = objectMapper.convertValue(
                    event.getMeta(), ClientEventMeta.UserGroupMembershipChanged.class);
            if (MembershipChangeType.JOINED == meta.getChangeType()) {
                registry.addGroupSubscription(event.getChannelId(), meta.getGroupId());
            } else if (MembershipChangeType.REMOVED == meta.getChangeType()) {
                registry.removeGroupSubscription(event.getChannelId(), meta.getGroupId());
            }
        }
        registry.send(event);
    }

    private void publish(ClientEventRedisEnvelope envelope) {
        try {
            redisTemplate.convertAndSend(CHANNEL, objectMapper.writeValueAsString(envelope));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Client event serialization failed", e);
        }
    }

    /** Redis 内部传输结构 */
    @Data
    private static class ClientEventRedisEnvelope {
        private String action;
        private ClientStateChangedMessage event;
        private String connectionId;
        private String userId;
        private String resourceId;
    }
}
