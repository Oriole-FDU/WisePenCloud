package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 资源访问权限变化类型，用于 ClientEventType.USER_RESOURCE_ACCESS_CHANGED、GROUP_RESOURCE_ACCESS_CHANGED 与 RESOURCE_ACCESS_CHANGED。
 */
@Getter
@AllArgsConstructor
public enum ResourceAccessChangeType {
    /** 资源权限配置变化 */
    PERMISSION_CHANGED("PERMISSION_CHANGED"),

    /** 向目标用户或小组授予资源权限 */
    GRANTED("GRANTED"),

    /** 撤销目标用户或小组的资源权限 */
    REVOKED("REVOKED"),

    /** 资源 ACL 重算完成 */
    ACL_RECALCULATED("ACL_RECALCULATED");

    @JsonValue
    private final String value;
}
