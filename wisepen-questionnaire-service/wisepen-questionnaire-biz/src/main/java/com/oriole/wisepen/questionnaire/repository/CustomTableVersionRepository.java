package com.oriole.wisepen.questionnaire.repository;

import com.oriole.wisepen.questionnaire.api.enums.TableVersionStatus;
import com.oriole.wisepen.questionnaire.domain.entity.TableVersionEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

@Repository
@RequiredArgsConstructor
public class CustomTableVersionRepository {
    private final MongoTemplate mongoTemplate;

    public boolean updateDraft(TableVersionEntity draft, Update update) {
        LocalDateTime previousUpdateTime = draft.getUpdateTime();
        Query query = Query.query(Criteria.where("id").is(draft.getId())
                .and("status").is(TableVersionStatus.DRAFT)
                .and("updateTime").is(previousUpdateTime));

        // MongoDB 的日期精度为毫秒，同毫秒写入也需要推进并发校验用的时间戳。
        LocalDateTime updateTime = LocalDateTime.now().truncatedTo(ChronoUnit.MILLIS);
        if (previousUpdateTime != null && !updateTime.isAfter(previousUpdateTime)) {
            updateTime = previousUpdateTime.plus(1, ChronoUnit.MILLIS);
        }
        return mongoTemplate.updateFirst(query, update.set("updateTime", updateTime), TableVersionEntity.class)
                .getMatchedCount() == 1;
    }
}
