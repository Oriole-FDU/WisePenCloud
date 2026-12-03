-- 用户服务数据库，先建表再启用建课入口。
CREATE TABLE IF NOT EXISTS user_course_create_request (
    user_id BIGINT NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    group_id BIGINT DEFAULT NULL,
    completed BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (user_id, request_id)
) ENGINE = InnoDB;
