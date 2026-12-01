package com.oriole.wisepen.resource.mq;

import cn.hutool.core.util.IdUtil;
import com.oriole.wisepen.common.mq.ReliablePublisher;
import com.oriole.wisepen.system.api.domain.mq.ClientStateChangedMessage;
import com.oriole.wisepen.system.api.enums.ClientEventType;
import io.github.springwolf.core.asyncapi.annotations.AsyncMessage;
import io.github.springwolf.core.asyncapi.annotations.AsyncOperation;
import io.github.springwolf.core.asyncapi.annotations.AsyncPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;

import static com.oriole.wisepen.system.api.constant.ClientEventTopicConstants.TOPIC_CLIENT_STATE_CHANGED;

/** resource-service 向 system-service 发布客户端状态失效事件的统一出口 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ResourceClientEventPublisher {

    private final ReliablePublisher reliablePublisher;

    @AsyncPublisher(operation = @AsyncOperation(
            channelName = TOPIC_CLIENT_STATE_CHANGED,
            description = "发布资源域客户端状态失效事件，供 system-service 按 USER、GROUP 或 RESOURCE 订阅域分发。",
            payloadType = ClientStateChangedMessage.class,
            message = @AsyncMessage(name = "ClientStateChangedMessage", title = "客户端状态失效事件")
    ))
    public void publish(ClientEventType eventType, String channelId, Object meta) {
        ClientStateChangedMessage event = ClientStateChangedMessage.builder()
                .eventId(IdUtil.fastSimpleUUID())
                .eventType(eventType)
                .channelType(eventType.getChannelType())
                .channelId(channelId)
                .occurredAt(Instant.now())
                .meta(meta)
                .build();
        String channelKey = eventType.getChannelType().getValue() + ":" + channelId;
        Runnable publishAction = () -> {
            reliablePublisher.publish(TOPIC_CLIENT_STATE_CHANGED, channelKey, event, event.getEventId());
            log.debug("resource client event publish requested. topic={} eventId={} eventType={} channelType={} channelId={}",
                    TOPIC_CLIENT_STATE_CHANGED, event.getEventId(), eventType, eventType.getChannelType(), channelId);
        };
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    publishAction.run();
                }
            });
        } else {
            publishAction.run();
        }
    }
}
