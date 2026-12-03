package com.oriole.wisepen.user.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CourseCreationMapper {
    @Insert("""
            INSERT INTO user_course_create_request (user_id, request_id, fingerprint)
            VALUES (#{userId}, #{requestId}, #{fingerprint})
            ON DUPLICATE KEY UPDATE request_id = request_id
            """)
    void claim(@Param("userId") Long userId, @Param("requestId") String requestId, @Param("fingerprint") String fingerprint);

    @Select("""
            SELECT fingerprint, group_id AS groupId, completed
            FROM user_course_create_request
            WHERE user_id = #{userId} AND request_id = #{requestId}
            FOR UPDATE
            """)
    Progress lock(@Param("userId") Long userId, @Param("requestId") String requestId);

    @Update("""
            UPDATE user_course_create_request
            SET group_id = #{groupId}, completed = #{completed}
            WHERE user_id = #{userId} AND request_id = #{requestId}
            """)
    void saveProgress(@Param("userId") Long userId, @Param("requestId") String requestId,
                      @Param("groupId") Long groupId, @Param("completed") boolean completed);

    record Progress(String fingerprint, Long groupId, boolean completed) {
    }
}
