package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 资源评论变化类型，用于 ClientEventType.RESOURCE_COMMENT_CHANGED。
 */
@Getter
@AllArgsConstructor
public enum CommentChangeType {
    /** 发布顶级评论 */
    COMMENT_CREATED("COMMENT_CREATED"),

    /** 发布回复 */
    REPLY_CREATED("REPLY_CREATED"),

    /** 删除评论或回复 */
    COMMENT_DELETED("COMMENT_DELETED"),

    /** 评论点赞状态变化 */
    COMMENT_LIKE_CHANGED("COMMENT_LIKE_CHANGED");

    @JsonValue
    private final String value;
}
