package com.oriole.wisepen.web.app.repository;

import com.oriole.wisepen.web.app.domain.entity.SingleHtmlPageStateEntity;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface SingleHtmlPageStateRepository extends MongoRepository<SingleHtmlPageStateEntity, String> {

    Optional<SingleHtmlPageStateEntity> findByUserIdAndResourceIdAndKey(Long userId, String resourceId, String key);

    List<SingleHtmlPageStateEntity> findByUserIdAndResourceId(Long userId, String resourceId);

    long countByUserIdAndResourceId(Long userId, String resourceId);

    void deleteByUserIdAndResourceIdAndKey(Long userId, String resourceId, String key);

    void deleteByResourceIdIn(List<String> resourceIds);
}
