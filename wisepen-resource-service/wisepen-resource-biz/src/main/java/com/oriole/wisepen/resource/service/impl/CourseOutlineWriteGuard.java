package com.oriole.wisepen.resource.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.model.FindOneAndUpdateOptions;
import com.mongodb.client.model.ReturnDocument;
import com.oriole.wisepen.common.core.domain.R;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.resource.constant.ResourceConstants;
import com.oriole.wisepen.resource.exception.ResourceError;
import com.oriole.wisepen.user.api.domain.base.CourseOutlineMetadata;
import com.oriole.wisepen.user.api.domain.base.GroupDisplayBase;
import com.oriole.wisepen.user.api.feign.RemoteUserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

@Component
@RequiredArgsConstructor
@Slf4j
public class CourseOutlineWriteGuard {
    private static final String WRITE_STATE = "course_outline_root_reservation";
    private static final long LEASE_MILLIS = 60_000;

    private final MongoTemplate mongoTemplate;
    private final RemoteUserService remoteUserService;
    private final ObjectMapper objectMapper;

    public void run(String groupId, Consumer<Lease> write) {
        withLock(groupId, lease -> {
            write.accept(lease);
            return null;
        });
    }

    public <T> T withLock(String groupId, Function<Lease, T> write) {
        if (groupId.startsWith(ResourceConstants.PERSONAL_GROUP_PREFIX)) {
            return write.apply(new Lease(groupId, null, null));
        }

        String leaseId = UUID.randomUUID().toString();
        Document available = new Document("$lte", List.of(
                new Document("$ifNull", List.of("$expiresAt", new Date(0))), "$$NOW"));
        Document fields = new Document("token", new Document("$cond", List.of(available, leaseId, "$token")))
                .append("expiresAt", new Document("$cond", List.of(
                        available, new Document("$add", List.of("$$NOW", LEASE_MILLIS)), "$expiresAt")));
        Document state;
        try {
            state = mongoTemplate.execute(WRITE_STATE, collection -> collection.findOneAndUpdate(
                    new Document("_id", groupId), List.of(new Document("$set", fields)),
                    new FindOneAndUpdateOptions().upsert(true).returnDocument(ReturnDocument.AFTER)));
        } catch (DuplicateKeyException e) {
            // 首次并发建立小组写入记录时，另一个请求可能先插入。
            throw new ServiceException(ResourceError.COURSE_OUTLINE_WRITE_BUSY);
        }
        if (state == null || !leaseId.equals(state.getString("token"))) {
            throw new ServiceException(ResourceError.COURSE_OUTLINE_WRITE_BUSY);
        }

        try {
            return write.apply(new Lease(groupId, leaseId, state.getDate("expiresAt")));
        } finally {
            try {
                mongoTemplate.updateFirst(Query.query(Criteria.where("_id").is(groupId).and("token").is(leaseId)),
                        new Update().unset("token").unset("expiresAt"), WRITE_STATE);
            } catch (DataAccessException e) {
                log.warn("course outline lease release failed. groupId={}", groupId, e);
            }
        }
    }

    public final class Lease {
        private final String groupId;
        private final String leaseId;
        private final Date expiresAt;

        private Lease(String groupId, String leaseId, Date expiresAt) {
            this.groupId = groupId;
            this.leaseId = leaseId;
            this.expiresAt = expiresAt;
        }

        Query beforeExpiry(Query query) {
            if (expiresAt != null) {
                // 由执行写入的 MongoDB 判断时间，进程暂停后不能凭旧的本机检查继续写入。
                query.addCriteria(Criteria.where("$expr").is(new Document("$lt", List.of("$$NOW", expiresAt))));
            }
            return query;
        }

        private Query ownedState() {
            return beforeExpiry(Query.query(Criteria.where("_id").is(groupId).and("token").is(leaseId)));
        }

        void checkActive() {
            if (expiresAt != null && !mongoTemplate.exists(ownedState(), WRITE_STATE)) {
                throw new ServiceException(ResourceError.COURSE_OUTLINE_WRITE_BUSY);
            }
        }
    }

    public String registeredRootId(String groupId) {
        String userGroupId = groupId.startsWith(ResourceConstants.MARKET_GROUP_PREFIX)
                ? groupId.substring(ResourceConstants.MARKET_GROUP_PREFIX.length()) : groupId;
        Long id = Long.valueOf(userGroupId);
        R<Map<Long, GroupDisplayBase>> result = remoteUserService.getGroupDisplayInfo(List.of(id));
        GroupDisplayBase group = result == null || result.getData() == null || !Integer.valueOf(200).equals(result.getCode())
                ? null : result.getData().get(id);
        if (group == null || group.getGroupType() == null) {
            throw new ServiceException(ResourceError.COURSE_OUTLINE_GROUP_UNAVAILABLE);
        }
        return CourseOutlineMetadata.registeredRootId(objectMapper, group);
    }

    public void assertStructureAllowed(String groupId, Collection<String> affectedTagIds) {
        if (groupId.startsWith(ResourceConstants.PERSONAL_GROUP_PREFIX)) return;
        String registered = registeredRootId(groupId);
        String reserved = reservedRootId(groupId);
        if ((registered != null && affectedTagIds.contains(registered))
                || (reserved != null && affectedTagIds.contains(reserved))) {
            throw new ServiceException(ResourceError.COURSE_OUTLINE_ROOT_PROTECTED);
        }
    }

    public void reserveRoot(Lease lease, String tagId) {
        String registered = registeredRootId(lease.groupId);
        if (registered != null && !registered.equals(tagId)) {
            throw new ServiceException(ResourceError.COURSE_OUTLINE_ROOT_PROTECTED);
        }
        Query available = lease.ownedState().addCriteria(new Criteria().orOperator(
                Criteria.where("tagId").is(null), Criteria.where("tagId").is(tagId)));
        if (mongoTemplate.updateFirst(available, new Update().set("tagId", tagId), WRITE_STATE).getMatchedCount() != 1) {
            lease.checkActive();
            throw new ServiceException(ResourceError.COURSE_OUTLINE_ROOT_PROTECTED);
        }
    }

    String reservedRootId(String groupId) {
        Document reserved = mongoTemplate.findById(groupId, Document.class, WRITE_STATE);
        return reserved == null ? null : reserved.getString("tagId");
    }
}
