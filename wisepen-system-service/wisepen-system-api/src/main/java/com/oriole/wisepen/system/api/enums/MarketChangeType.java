package com.oriole.wisepen.system.api.enums;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 资源市场变化类型，用于 ClientEventType.RESOURCE_MARKET_CHANGED。
 */
@Getter
@AllArgsConstructor
public enum MarketChangeType {
    /** 提交上架信息 */
    SALE_SUBMITTED("SALE_SUBMITTED"),

    /** 资源下架 */
    OFF_SHELVED("OFF_SHELVED"),

    /** 管理员完成审核 */
    AUDITED("AUDITED"),

    /** 资源被购买 */
    PURCHASED("PURCHASED");

    @JsonValue
    private final String value;
}
