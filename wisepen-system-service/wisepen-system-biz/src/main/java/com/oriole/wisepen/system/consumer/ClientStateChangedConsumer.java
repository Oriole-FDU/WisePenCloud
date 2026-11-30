package com.oriole.wisepen.system.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oriole.wisepen.system.api.domain.mq.ClientStateChangedMessage;
import com.oriole.wisepen.system.service.event.ClientEventRedisBus;
import io.github.springwolf.core.asyncapi.annotations.AsyncListener;
import io.github.springwolf.core.asyncapi.annotations.AsyncMessage;
import io.github.springwolf.core.asyncapi.annotations.AsyncOperation;
import io.github.springwolf.plugins.kafka.asyncapi.annotations.KafkaAsyncOperationBinding;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import static com.oriole.wisepen.system.api.constant.ClientEventTopicConstants.TOPIC_CLIENT_STATE_CHANGED;

@Slf4j
@Component
@RequiredArgsConstructor
public class ClientStateChangedConsumer {

    private final ClientEventRedisBus redisBus;
    private final ObjectMapper objectMapper;

    @KafkaListener(
            topics = TOPIC_CLIENT_STATE_CHANGED,
            groupId = "wisepen-system-client-state-event-group",
            properties = {
                    "spring.json.use.type.headers:false",
                    "spring.json.value.default.type:com.oriole.wisepen.system.api.domain.mq.ClientStateChangedMessage"
            }
    )
    @AsyncListener(operation = @AsyncOperation(
            channelName = TOPIC_CLIENT_STATE_CHANGED,
            description = "消费客户端状态失效事件，并通过 system 服务实例向 USER、GROUP 或 RESOURCE 订阅者分发。",
            payloadType = ClientStateChangedMessage.class,
            message = @AsyncMessage(name = "ClientStateChangedMessage", title = "客户端状态失效事件")
    ))
    @KafkaAsyncOperationBinding(groupId = "wisepen-system-client-state-event-group")
    public void onClientStateChanged(ClientStateChangedMessage event) {
        if (event == null) {
            log.warn("client state event rejected. topic={} reason=\"empty payload\"", TOPIC_CLIENT_STATE_CHANGED);
            return;
        }
        log.info("client state event received. topic={} eventId={} eventType={} channelType={} channelId={}",
                TOPIC_CLIENT_STATE_CHANGED, event.getEventId(), event.getEventType(),
                event.getChannelType(), event.getChannelId());
        if (!isValid(event)) {
            log.warn("client state event rejected. topic={} eventId={} eventType={} channelType={} channelId={}",
                    TOPIC_CLIENT_STATE_CHANGED, event.getEventId(), event.getEventType(),
                    event.getChannelType(), event.getChannelId());
            return;
        }
        try {
            redisBus.publishEvent(event);
            log.debug("client state event dispatched. topic={} eventId={}", TOPIC_CLIENT_STATE_CHANGED, event.getEventId());
        } catch (Exception e) {
            log.error("client state event dispatch failed. topic={} eventId={}",
                    TOPIC_CLIENT_STATE_CHANGED, event.getEventId(), e);
            throw e;
        }
    }

    private boolean isValid(ClientStateChangedMessage event) {
        boolean envelopeValid = Integer.valueOf(1).equals(event.getSchemaVersion())
                && StringUtils.hasText(event.getEventId())
                && event.getEventType() != null
                && event.getEventType().getChannelType() == event.getChannelType()
                && StringUtils.hasText(event.getChannelId())
                && event.getOccurredAt() != null;
        if (!envelopeValid) {
            return false;
        }
        Class<?> metaType = event.getEventType().getMetaType();
        if (metaType == Void.class) {
            return event.getMeta() == null;
        }
        if (event.getMeta() == null) {
            return false;
        }
        try {
            objectMapper.convertValue(event.getMeta(), metaType);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
