package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 资源统计变化类型，用于 ClientEventType.RESOURCE_METRICS_CHANGED。评分人数与总分属于同一次评分变化，统一为 SCORE_CHANGED。
 */
@Getter
@AllArgsConstructor
public enum ResourceMetricsChangeType {
    /** 阅读数变化 */
    READ_COUNT("READ_COUNT"),

    /** 点赞数变化 */
    LIKE_COUNT("LIKE_COUNT"),

    /** 收藏数变化 */
    FAVORITE_COUNT("FAVORITE_COUNT"),

    /** 评论数变化 */
    COMMENT_COUNT("COMMENT_COUNT"),

    /** 评分统计变化 */
    SCORE_CHANGED("SCORE_CHANGED");

    @JsonValue
    private final String value;
}
