package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 资源实体变化类型，用于 ClientEventType.RESOURCE_ENTITY_CHANGED。
 */
@Getter
@AllArgsConstructor
public enum ResourceEntityChangeType {
    /** 资源重命名 */
    RENAMED("RENAMED"),

    /** 资源属性更新 */
    ATTRIBUTES_CHANGED("ATTRIBUTES_CHANGED"),

    /** 资源 AI 计费审批状态变化 */
    AI_BILLING_APPROVAL_CHANGED("AI_BILLING_APPROVAL_CHANGED");

    @JsonValue
    private final String value;
}
