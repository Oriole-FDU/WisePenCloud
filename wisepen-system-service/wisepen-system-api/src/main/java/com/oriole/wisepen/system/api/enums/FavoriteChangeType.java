package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 收藏变化类型，用于 ClientEventType.USER_FAVORITES_CHANGED。
 */
@Getter
@AllArgsConstructor
public enum FavoriteChangeType {
    /** 资源被收藏 */
    RESOURCE_FAVORITED("RESOURCE_FAVORITED"),

    /** 资源被取消收藏 */
    RESOURCE_UNFAVORITED("RESOURCE_UNFAVORITED"),

    /** 资源归属的收藏集合变化 */
    COLLECTIONS_CHANGED("COLLECTIONS_CHANGED"),

    /** 收藏集合创建 */
    COLLECTION_CREATED("COLLECTION_CREATED"),

    /** 收藏集合信息更新 */
    COLLECTION_UPDATED("COLLECTION_UPDATED"),

    /** 收藏集合删除 */
    COLLECTION_DELETED("COLLECTION_DELETED"),

    /** 已删除资源从收藏中清理 */
    RESOURCE_DELETED("RESOURCE_DELETED");

    @JsonValue
    private final String value;
}
