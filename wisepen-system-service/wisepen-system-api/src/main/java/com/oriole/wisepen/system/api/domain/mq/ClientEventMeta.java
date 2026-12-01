package com.oriole.wisepen.system.api.domain.mq;

import com.oriole.wisepen.system.api.enums.CommentChangeType;
import com.oriole.wisepen.system.api.enums.FavoriteChangeType;
import com.oriole.wisepen.system.api.enums.GroupConfigChangeType;
import com.oriole.wisepen.system.api.enums.GroupWalletChangeType;
import com.oriole.wisepen.system.api.enums.InlineCommentChangeType;
import com.oriole.wisepen.system.api.enums.MarketChangeType;
import com.oriole.wisepen.system.api.enums.MembershipChangeType;
import com.oriole.wisepen.system.api.enums.ResourceAccessChangeType;
import com.oriole.wisepen.system.api.enums.ResourceEntityChangeType;
import com.oriole.wisepen.system.api.enums.ResourceMetricsChangeType;
import com.oriole.wisepen.system.api.enums.ResourceSpaceChangeType;
import com.oriole.wisepen.system.api.enums.UserWalletChangeType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 客户端状态事件的 meta 契约
 */
public final class ClientEventMeta {

    private ClientEventMeta() {
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResourceSpaceChanged {
        private ResourceSpaceChangeType changeType;
        private List<String> resourceIds;
        private List<String> tagIds;
        private String sourceTagId;
        private String targetTagId;
        private Boolean fullInvalidation;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class FavoriteChanged {
        private FavoriteChangeType changeType;
        private String resourceId;
        private String collectionId;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UserGroupMembershipChanged {
        private MembershipChangeType changeType;
        private String groupId;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UserResourceAccessChanged {
        private String resourceId;
        private ResourceAccessChangeType changeType;
        private List<String> changedActions;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UserTaskChanged {
        private String taskCode;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class UserWalletChanged {
        private UserWalletChangeType changeType;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GroupMembershipChanged {
        private MembershipChangeType changeType;
        private String memberUserId;
        private String oldRole;
        private String newRole;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GroupResourceAccessChanged {
        private ResourceAccessChangeType changeType;
        private List<String> resourceIds;
        private Boolean fullInvalidation;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GroupConfigChanged {
        private GroupConfigChangeType changeType;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class GroupWalletChanged {
        private GroupWalletChangeType changeType;
        private String memberUserId;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResourceEntityChanged {
        private ResourceEntityChangeType changeType;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResourceStatusChanged {
        private String oldStatus;
        private String newStatus;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResourceMetricsChanged {
        private ResourceMetricsChangeType changeType;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResourceCommentChanged {
        private CommentChangeType changeType;
        private String commentId;
        private String rootCommentId;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResourceInlineCommentChanged {
        private InlineCommentChangeType changeType;
        private String inlineCommentId;
        private Integer contentVersion;
        private String itemId;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResourceMarketChanged {
        private MarketChangeType changeType;
        private String newStatus;
        private Integer offerVersion;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ResourceAccessChanged {
        private ResourceAccessChangeType changeType;
    }
}
