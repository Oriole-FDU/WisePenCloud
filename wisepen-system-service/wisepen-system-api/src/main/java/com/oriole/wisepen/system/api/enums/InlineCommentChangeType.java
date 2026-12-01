package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 资源行内批注变化类型，用于 ClientEventType.RESOURCE_INLINE_COMMENT_CHANGED。
 */
@Getter
@AllArgsConstructor
public enum InlineCommentChangeType {
    /** 创建行内批注 */
    CREATED("CREATED"),

    /** 追加批注消息 */
    ITEM_ADDED("ITEM_ADDED"),

    /** 修改批注消息 */
    ITEM_UPDATED("ITEM_UPDATED"),

    /** 删除批注消息 */
    ITEM_DELETED("ITEM_DELETED"),

    /** 批注消息表情变化 */
    REACTION_CHANGED("REACTION_CHANGED"),

    /** 批注被标记为已解决 */
    RESOLVED("RESOLVED"),

    /** 批注恢复为未解决 */
    UNRESOLVED("UNRESOLVED");

    @JsonValue
    private final String value;
}
