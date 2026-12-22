package com.oriole.wisepen.resource.service;

import com.oriole.wisepen.common.core.domain.PageR;
import com.oriole.wisepen.resource.domain.dto.req.MarketPurchaseRequest;
import com.oriole.wisepen.resource.domain.dto.req.MarketSaleAuditRequest;
import com.oriole.wisepen.resource.domain.dto.req.MarketSaleOffShelfRequest;
import com.oriole.wisepen.resource.domain.dto.req.MarketSalePublishRequest;
import com.oriole.wisepen.resource.domain.dto.res.MarketOrderResponse;
import com.oriole.wisepen.resource.domain.dto.res.MarketSaleInfoResponse;

public interface IMarketService {

    void publishSaleInfo(MarketSalePublishRequest request);

    void offShelfSaleInfo(MarketSaleOffShelfRequest request);

    MarketSaleInfoResponse getSaleInfo(String resourceId, String marketGroupId);

    void auditSaleInfo(MarketSaleAuditRequest request, String operatorId);

    MarketOrderResponse purchaseResource(MarketPurchaseRequest request, String buyerId);

    PageR<MarketOrderResponse> listOrders(String buyerId, int page, int size);
}
