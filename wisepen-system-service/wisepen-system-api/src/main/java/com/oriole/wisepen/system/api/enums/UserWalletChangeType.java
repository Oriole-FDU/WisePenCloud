package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 用户钱包变化类型，用于 ClientEventType.USER_WALLET_CHANGED。余额变动会同时产生流水并改变个人用量，前端按 BALANCE_CHANGED 一并刷新。
 */
@Getter
@AllArgsConstructor
public enum UserWalletChangeType {
    /** 个人信息点或金币余额变化 */
    BALANCE_CHANGED("BALANCE_CHANGED"),

    /** 所在小组给当前用户设置的信息点额度变化 */
    GROUP_TOKEN_LIMIT_CHANGED("GROUP_TOKEN_LIMIT_CHANGED"),

    /** 当前用户在小组成员用量变化 */
    GROUP_TOKEN_USAGE_CHANGED("GROUP_TOKEN_USAGE_CHANGED");

    @JsonValue
    private final String value;
}
