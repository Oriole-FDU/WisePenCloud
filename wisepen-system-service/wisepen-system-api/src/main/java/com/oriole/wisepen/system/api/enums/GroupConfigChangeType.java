package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 小组配置变化类型，用于 ClientEventType.GROUP_CONFIG_CHANGED。小组资源配置一次请求会同时改动多个子项，统一为 RESOURCE_CONFIG_CHANGED。
 */
@Getter
@AllArgsConstructor
public enum GroupConfigChangeType {
    /** 小组基础信息变化 */
    GROUP_INFO("GROUP_INFO"),

    /** 小组 AI 计费策略变化 */
    AI_BILLING_POLICY("AI_BILLING_POLICY"),

    /** 小组资源配置变化 */
    RESOURCE_CONFIG_CHANGED("RESOURCE_CONFIG_CHANGED"),

    /** 资源 AI 计费审批变化 */
    RESOURCE_AI_BILLING_APPROVAL("RESOURCE_AI_BILLING_APPROVAL");

    @JsonValue
    private final String value;
}
