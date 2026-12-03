package com.oriole.wisepen.resource.constant;

import com.oriole.wisepen.common.core.domain.IBusinessSubject;

import java.util.Locale;

public enum ResourceSubject implements IBusinessSubject {
    TAG_NODE,
    TAG_PATH_NODE,
    TAG_TREE,
    COURSE_OUTLINE,
    RESOURCE,
    RESOURCE_TAG,
    FILE_ORG_LOGIC,
    MARKET,
    FAVORITE,
    COMMENT;

    @Override
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }
}