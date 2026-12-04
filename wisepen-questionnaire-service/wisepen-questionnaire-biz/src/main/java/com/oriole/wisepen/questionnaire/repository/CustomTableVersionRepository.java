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

@Repository
@RequiredArgsConstructor
public class CustomTableVersionRepository {
    private final MongoTemplate mongoTemplate;

    public void updateDraft(TableVersionEntity draft, Update update) {
        Query query = Query.query(Criteria.where("id").is(draft.getId())
                .and("status").is(TableVersionStatus.DRAFT));

        mongoTemplate.updateFirst(query, update.set("updateTime", LocalDateTime.now()), TableVersionEntity.class);
    }
}
