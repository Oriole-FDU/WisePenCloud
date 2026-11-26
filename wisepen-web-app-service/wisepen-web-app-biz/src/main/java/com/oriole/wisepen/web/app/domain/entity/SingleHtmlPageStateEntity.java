package com.oriole.wisepen.web.app.domain.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "wisepen_single_html_page_states")
@CompoundIndex(
        name = "idx_user_resource_key",
        def = "{'userId': 1, 'resourceId': 1, 'key': 1}",
        unique = true
)
public class SingleHtmlPageStateEntity {
    @Id
    private String singleHtmlPageStateId;

    private Long userId;
    private String resourceId;
    private String key;
    private String value;

    @CreatedDate
    private LocalDateTime createTime;

    @LastModifiedDate
    private LocalDateTime updateTime;
}
