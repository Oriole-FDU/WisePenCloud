package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 小组成员关系变化类型，用于 ClientEventType.USER_GROUP_MEMBERSHIP_CHANGED 与 GROUP_MEMBERSHIP_CHANGED。
 */
@Getter
@AllArgsConstructor
public enum MembershipChangeType {
    /** 加入小组 */
    JOINED("JOINED"),

    /** 离开或被移出小组 */
    REMOVED("REMOVED"),

    /** 小组角色变化 */
    ROLE_CHANGED("ROLE_CHANGED");

    @JsonValue
    private final String value;
}
