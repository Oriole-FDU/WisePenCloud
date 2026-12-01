package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 资源空间变化类型，用于 ClientEventType.USER_RESOURCE_SPACE_CHANGED 与 GROUP_RESOURCE_SPACE_CHANGED。
 */
@Getter
@AllArgsConstructor
public enum ResourceSpaceChangeType {
    /** 资源被移入回收站 */
    RESOURCE_TRASHED("RESOURCE_TRASHED"),

    /** 资源个人路径标签变化 */
    RESOURCE_PATH_CHANGED("RESOURCE_PATH_CHANGED"),

    /** 资源普通标签或小组标签集合变化 */
    RESOURCE_TAGS_CHANGED("RESOURCE_TAGS_CHANGED"),

    /** 资源被挂载到小组标签 */
    RESOURCE_MOUNTED("RESOURCE_MOUNTED"),

    /** 资源被解除小组标签挂载 */
    RESOURCE_UNMOUNTED("RESOURCE_UNMOUNTED"),

    /** 资源在小组标签间移动 */
    RESOURCE_MOVED("RESOURCE_MOVED"),

    /** 资源自身属性变化导致空间列表需要刷新 */
    RESOURCE_UPDATED("RESOURCE_UPDATED"),

    /** 资源被删除 */
    RESOURCE_DELETED("RESOURCE_DELETED"),

    /** 标签节点创建 */
    TAG_CREATED("TAG_CREATED"),

    /** 标签节点更新 */
    TAG_UPDATED("TAG_UPDATED"),

    /** 标签节点移动 */
    TAG_MOVED("TAG_MOVED"),

    /** 标签节点删除 */
    TAG_DELETED("TAG_DELETED");

    @JsonValue
    private final String value;
}
