package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import com.oriole.wisepen.system.api.domain.mq.ClientEventMeta;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ClientEventType {
    USER_RESOURCE_SPACE_CHANGED("USER_RESOURCE_SPACE_CHANGED", ClientEventChannelType.USER, ClientEventMeta.ResourceSpaceChanged.class),
    USER_FAVORITES_CHANGED("USER_FAVORITES_CHANGED", ClientEventChannelType.USER, ClientEventMeta.FavoriteChanged.class),
    USER_INBOX_CHANGED("USER_INBOX_CHANGED", ClientEventChannelType.USER, Void.class),
    USER_GROUP_MEMBERSHIP_CHANGED("USER_GROUP_MEMBERSHIP_CHANGED", ClientEventChannelType.USER, ClientEventMeta.UserGroupMembershipChanged.class),
    USER_RESOURCE_ACCESS_CHANGED("USER_RESOURCE_ACCESS_CHANGED", ClientEventChannelType.USER, ClientEventMeta.UserResourceAccessChanged.class),
    USER_TASK_CHANGED("USER_TASK_CHANGED", ClientEventChannelType.USER, ClientEventMeta.UserTaskChanged.class),
    USER_WALLET_CHANGED("USER_WALLET_CHANGED", ClientEventChannelType.USER, ClientEventMeta.UserWalletChanged.class),
    GROUP_RESOURCE_SPACE_CHANGED("GROUP_RESOURCE_SPACE_CHANGED", ClientEventChannelType.GROUP, ClientEventMeta.ResourceSpaceChanged.class),
    GROUP_MEMBERSHIP_CHANGED("GROUP_MEMBERSHIP_CHANGED", ClientEventChannelType.GROUP, ClientEventMeta.GroupMembershipChanged.class),
    GROUP_RESOURCE_ACCESS_CHANGED("GROUP_RESOURCE_ACCESS_CHANGED", ClientEventChannelType.GROUP, ClientEventMeta.GroupResourceAccessChanged.class),
    GROUP_CONFIG_CHANGED("GROUP_CONFIG_CHANGED", ClientEventChannelType.GROUP, ClientEventMeta.GroupConfigChanged.class),
    GROUP_WALLET_CHANGED("GROUP_WALLET_CHANGED", ClientEventChannelType.GROUP, ClientEventMeta.GroupWalletChanged.class),
    RESOURCE_ENTITY_CHANGED("RESOURCE_ENTITY_CHANGED", ClientEventChannelType.RESOURCE, ClientEventMeta.ResourceEntityChanged.class),
    RESOURCE_STATUS_CHANGED("RESOURCE_STATUS_CHANGED", ClientEventChannelType.RESOURCE, ClientEventMeta.ResourceStatusChanged.class),
    RESOURCE_METRICS_CHANGED("RESOURCE_METRICS_CHANGED", ClientEventChannelType.RESOURCE, ClientEventMeta.ResourceMetricsChanged.class),
    RESOURCE_COMMENT_CHANGED("RESOURCE_COMMENT_CHANGED", ClientEventChannelType.RESOURCE, ClientEventMeta.ResourceCommentChanged.class),
    RESOURCE_INLINE_COMMENT_CHANGED("RESOURCE_INLINE_COMMENT_CHANGED", ClientEventChannelType.RESOURCE, ClientEventMeta.ResourceInlineCommentChanged.class),
    RESOURCE_MARKET_CHANGED("RESOURCE_MARKET_CHANGED", ClientEventChannelType.RESOURCE, ClientEventMeta.ResourceMarketChanged.class),
    RESOURCE_ACCESS_CHANGED("RESOURCE_ACCESS_CHANGED", ClientEventChannelType.RESOURCE, ClientEventMeta.ResourceAccessChanged.class),
    RESOURCE_DELETED("RESOURCE_DELETED", ClientEventChannelType.RESOURCE, Void.class);

    @JsonValue
    private final String value;
    private final ClientEventChannelType channelType;
    private final Class<?> metaType;
}
