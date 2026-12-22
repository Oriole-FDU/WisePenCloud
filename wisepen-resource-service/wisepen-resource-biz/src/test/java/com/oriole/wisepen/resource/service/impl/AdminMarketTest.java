package com.oriole.wisepen.resource.service.impl;

import com.mongodb.client.result.UpdateResult;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.resource.domain.GroupTagBind;
import com.oriole.wisepen.resource.domain.MarketSaleInfo;
import com.oriole.wisepen.resource.domain.base.MarketSaleTierBase;
import com.oriole.wisepen.resource.domain.dto.req.MarketSaleAuditRequest;
import com.oriole.wisepen.resource.domain.entity.MarketESIndexEntity;
import com.oriole.wisepen.resource.domain.entity.ResourceItemEntity;
import com.oriole.wisepen.resource.enums.MarketSaleStatus;
import com.oriole.wisepen.resource.enums.ResourceAction;
import com.oriole.wisepen.resource.enums.SearchScope;
import com.oriole.wisepen.resource.exception.ResourceError;
import com.oriole.wisepen.resource.mq.IResourceEventPublisher;
import com.oriole.wisepen.resource.mq.ResourceClientEventPublisher;
import com.oriole.wisepen.resource.service.IResourceService;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminMarketTest {

    private final IResourceService resources = mock(IResourceService.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final IResourceEventPublisher acl = mock(IResourceEventPublisher.class);
    private final ResourceClientEventPublisher client = mock(ResourceClientEventPublisher.class);
    private final ApplicationEventPublisher index = mock(ApplicationEventPublisher.class);
    private final MarketServiceImpl service = new MarketServiceImpl(
            resources, mongo, null, null, acl, client, null, null, index);
    private final MarketSaleAuditRequest request = new MarketSaleAuditRequest();

    AdminMarketTest() {
        MarketSaleInfo sale = new MarketSaleInfo();
        sale.setStatus(MarketSaleStatus.PENDING_REVIEW);
        sale.setOfferVersion(2);
        sale.setAuditMessage("审核说明");
        sale.setMarketSaleTiers(List.of(MarketSaleTierBase.builder()
                .offerId("tier").grantedActionsMask(ResourceAction.VIEW.getCode()).price(0).build()));
        GroupTagBind bind = new GroupTagBind();
        bind.setGroupId("301");
        bind.setMarketSaleInfo(sale);
        ResourceItemEntity item = new ResourceItemEntity();
        item.setResourceId("sample");
        item.setGroupBinds(List.of(bind));
        item.setOverrideGrantedActionsMask(Map.of("301", 0, "302", 8));
        when(resources.getResourceEntity("sample")).thenReturn(item);
        request.setResourceId("sample");
        request.setMarketGroupId("301");
        request.setOfferVersion(2);
        request.setExpectedStatus(MarketSaleStatus.PENDING_REVIEW);
        request.setExpectedOfferIds(List.of("tier"));
        request.setStatus(MarketSaleStatus.PUBLISHED);
    }

    @Test
    void detailIsBoundToOneGroup() {
        var info = service.getSaleInfo("sample", "301");
        assertEquals("审核说明", info.getAuditMessage());
        assertEquals(List.of(ResourceAction.VIEW), info.getMarketSaleTiers().getFirst().getGrantedActions());
        assertSame(ResourceError.MARKET_SALE_INFO_NOT_FOUND,
                assertThrows(ServiceException.class, () -> service.getSaleInfo("sample", "302")).getErrorResult());
    }

    @Test
    void staleReviewsNeverWrite() {
        request.setOfferVersion(1);
        assertConflict();
        request.setOfferVersion(2);
        request.setExpectedStatus(MarketSaleStatus.PUBLISHED);
        assertConflict();
        request.setExpectedStatus(MarketSaleStatus.PENDING_REVIEW);
        request.setExpectedOfferIds(List.of("replaced"));
        assertConflict();
        verifyNoInteractions(mongo, acl, client, index);
    }

    @Test
    void rejectionAndBanRequireReason() {
        for (var target : List.of(MarketSaleStatus.REJECTED, MarketSaleStatus.BANNED)) {
            request.setStatus(target);
            request.setAuditMessage("   ");
            assertSame(ResourceError.MARKET_AUDIT_MESSAGE_INVALID,
                    assertThrows(ServiceException.class, () -> service.auditSaleInfo(request, "test")).getErrorResult());
        }
        verifyNoInteractions(mongo, acl, client, index);
    }

    @Test
    void lostRaceDoesNotPublishEvents() {
        mockUpdate(0);
        assertConflict();
        verifyNoInteractions(acl, client, index);
    }

    @Test
    void publishOnlyReleasesTheTargetGroup() {
        mockUpdate(1);
        service.auditSaleInfo(request, "test");
        var query = ArgumentCaptor.forClass(Query.class);
        var update = ArgumentCaptor.forClass(Update.class);
        verify(mongo).updateFirst(query.capture(), update.capture(), eq(ResourceItemEntity.class));
        Document bind = query.getValue().getQueryObject().get("groupBinds", Document.class).get("$elemMatch", Document.class);
        assertEquals("301", bind.get("groupId"));
        assertEquals(2, bind.get("marketSaleInfo.offerVersion"));
        assertEquals("tier", bind.get("marketSaleInfo.marketSaleTiers.0.offerId"));
        Document fields = update.getValue().getUpdateObject().get("$set", Document.class);
        assertEquals(Map.of("302", 8), fields.get("overrideGrantedActionsMask"));
        assertEquals("test", fields.get("groupBinds.$.marketSaleInfo.auditorId"));
        verify(acl).publishAclRecalculateEvent("sample", "MARKET_SALE_INFO_PUBLISHED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void blankKeywordKeepsScopeGroupAndStatusFilters() {
        var es = mock(ElasticsearchOperations.class);
        SearchHits<MarketESIndexEntity> hits = mock(SearchHits.class);
        when(hits.getSearchHits()).thenReturn(List.of());
        when(es.search(any(NativeQuery.class), eq(MarketESIndexEntity.class), any(IndexCoordinates.class))).thenReturn(hits);
        var search = new SearchQueryServiceImpl(es);
        search.marketSearch("  ", "301", SearchScope.NOTE, MarketSaleStatus.PENDING_REVIEW, 2, 10);
        var capture = ArgumentCaptor.forClass(NativeQuery.class);
        verify(es).search(capture.capture(), eq(MarketESIndexEntity.class), any(IndexCoordinates.class));
        var query = capture.getValue().getQuery().bool();
        assertTrue(query.must().isEmpty());
        assertEquals(3, query.filter().size());
        assertEquals(1, capture.getValue().getPageable().getPageNumber());
    }

    private void mockUpdate(long count) {
        when(mongo.updateFirst(any(Query.class), any(Update.class), eq(ResourceItemEntity.class)))
                .thenReturn(UpdateResult.acknowledged(count, count, null));
    }

    private void assertConflict() {
        assertSame(ResourceError.MARKET_AUDIT_VERSION_CONFLICT,
                assertThrows(ServiceException.class, () -> service.auditSaleInfo(request, "test")).getErrorResult());
    }
}
