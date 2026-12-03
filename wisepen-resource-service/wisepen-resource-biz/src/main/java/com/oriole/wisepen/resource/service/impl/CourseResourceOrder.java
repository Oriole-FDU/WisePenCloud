package com.oriole.wisepen.resource.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.oriole.wisepen.user.api.domain.base.CourseOutlineMetadata;

import java.util.ArrayList;
import java.util.List;

final class CourseResourceOrder {
    private CourseResourceOrder() {
    }

    static List<String> read(ObjectMapper mapper, String metadata) {
        ObjectNode meta = CourseOutlineMetadata.object(mapper, metadata);
        JsonNode order = meta == null ? null : meta.get("resourceOrder");
        if (order == null || !order.isArray()) return List.of();
        List<String> ids = new ArrayList<>();
        order.forEach(node -> {
            if (node.isTextual()) ids.add(node.textValue());
        });
        return ids;
    }
}
