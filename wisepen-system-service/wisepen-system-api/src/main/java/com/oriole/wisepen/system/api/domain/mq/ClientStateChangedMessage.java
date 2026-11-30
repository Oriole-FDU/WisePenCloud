package com.oriole.wisepen.system.api.domain.mq;

import com.oriole.wisepen.system.api.enums.ClientEventChannelType;
import com.oriole.wisepen.system.api.enums.ClientEventType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;

/**
 * 面向前端的状态失效事件。消息只提示客户端重新查询，不承载权威业务状态。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClientStateChangedMessage implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Builder.Default
    private Integer schemaVersion = 1;
    private String eventId;
    private ClientEventType eventType;
    private ClientEventChannelType channelType;
    private String channelId;
    private Instant occurredAt;
    private Object meta;
}
