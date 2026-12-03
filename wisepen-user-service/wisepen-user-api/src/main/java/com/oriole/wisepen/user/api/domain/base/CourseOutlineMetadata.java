package com.oriole.wisepen.user.api.domain.base;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.oriole.wisepen.common.core.domain.enums.GroupType;

public final class CourseOutlineMetadata {
    public static final String SCHEMA = "wisepen.course.v1";
    public static final String ROOT_ID = "outlineRootTagId";

    private CourseOutlineMetadata() {
    }

    public static ObjectNode object(ObjectMapper mapper, String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return mapper.readTree(value) instanceof ObjectNode object ? object : null;
        } catch (JsonProcessingException e) {
            // 小组元数据也允许存放其他客户端的非课程数据。
            return null;
        }
    }

    public static ObjectNode course(ObjectNode metadata) {
        return metadata != null && metadata.get("course") instanceof ObjectNode course
                && SCHEMA.equals(course.path("schema").asText()) ? course : null;
    }

    public static String rootId(ObjectNode course) {
        JsonNode root = course == null ? null : course.get(ROOT_ID);
        return root != null && root.isTextual() && !root.textValue().isBlank() ? root.textValue() : null;
    }

    public static String registeredRootId(ObjectMapper mapper, GroupDisplayBase group) {
        return group.getGroupType() == GroupType.ADVANCED_GROUP
                ? rootId(course(object(mapper, group.getGroupMetaInfo()))) : null;
    }
}
