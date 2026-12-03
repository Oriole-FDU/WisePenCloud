package com.oriole.wisepen.resource.domain.entity;

import com.oriole.wisepen.resource.domain.base.TagInfoPermissionBase;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDateTime;
import java.util.List;

@EqualsAndHashCode(callSuper = true)
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "wisepen_tags")
public class TagEntity extends TagInfoPermissionBase {
    @Id
    private String tagId;
    private String parentId;     // 父节点 ID，根节点可设为 "0" 或 null

    // 祖先数组，例如：["root_id", "level1_id", "level2_id"], 用于子树查询和级联删除
    private List<String> ancestors;

    private String lastCourseOutlineEdit;

    @CreatedDate
    private LocalDateTime createTime;
    @LastModifiedDate
    private LocalDateTime updateTime;
}