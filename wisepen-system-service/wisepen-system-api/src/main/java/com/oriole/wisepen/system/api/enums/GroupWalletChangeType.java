package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 小组钱包变化类型，用于 ClientEventType.GROUP_WALLET_CHANGED。
 */
@Getter
@AllArgsConstructor
public enum GroupWalletChangeType {
    /** 小组信息点余额变化 */
    BALANCE_CHANGED("BALANCE_CHANGED"),

    /** 小组信息点用量变化 */
    USAGE_CHANGED("USAGE_CHANGED"),

    /** 成员信息点额度变化 */
    MEMBER_TOKEN_LIMIT_CHANGED("MEMBER_TOKEN_LIMIT_CHANGED"),

    /** 成员信息点用量变化 */
    MEMBER_TOKEN_USAGE_CHANGED("MEMBER_TOKEN_USAGE_CHANGED");

    @JsonValue
    private final String value;
}
