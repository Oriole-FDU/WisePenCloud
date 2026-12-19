package com.oriole.wisepen.user.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oriole.wisepen.common.core.domain.enums.IdentityType;
import com.oriole.wisepen.common.core.domain.enums.UserStatus;
import com.oriole.wisepen.user.api.domain.dto.req.UserInfoAdminUpdateRequest;
import com.oriole.wisepen.user.cache.RedisCacheManager;
import com.oriole.wisepen.user.domain.entity.UserEntity;
import com.oriole.wisepen.user.domain.entity.UserProfileEntity;
import com.oriole.wisepen.user.mapper.UserMapper;
import com.oriole.wisepen.user.mapper.UserProfileMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminUserManagementTest {
    @Mock UserMapper users;
    @Mock UserProfileMapper profiles;
    @Mock RedisCacheManager sessions;
    @InjectMocks UserServiceImpl service;

    @BeforeAll
    static void initTables() {
        MapperBuilderAssistant builder = new MapperBuilderAssistant(new MybatisConfiguration(), "admin-user-test");
        TableInfoHelper.initTableInfo(builder, UserEntity.class);
        TableInfoHelper.initTableInfo(builder, UserProfileEntity.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"示例", "demo_user", "12345XH6789", "9223372036854775808", "9223372036854775807"})
    void matchesTextAndAddsIdOnlyWhenRepresentable(String keyword) {
        when(users.selectPage(any(Page.class), any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<UserEntity> query = invocation.getArgument(1);
            String sql = query.getSqlSegment();
            assertTrue(sql.contains("real_name LIKE"));
            assertTrue(sql.contains("campus_no ="));
            assertTrue(sql.contains("username ="));
            assertTrue(sql.contains("user_status ="));
            assertTrue(sql.contains("identity_type ="));
            boolean validId = keyword.equals(Long.toString(Long.MAX_VALUE));
            assertEquals(validId, sql.contains("user_id ="));
            assertEquals(validId, query.getParamNameValuePairs().containsValue(Long.MAX_VALUE));
            assertTrue(query.getParamNameValuePairs().containsValue(keyword));
            return invocation.getArgument(0);
        });

        service.getUserListAdmin(1, 20, " " + keyword + " ", UserStatus.NORMAL, IdentityType.STUDENT);
        verify(users).selectPage(any(Page.class), any());
    }

    @Test
    void changingToAdminDoesNotIssueEmptyProfileUpdate() {
        changeIdentity(IdentityType.STUDENT, IdentityType.ADMIN);
        verifyNoInteractions(profiles);
    }

    @Test
    void changingToTeacherStillClearsStudentFields() {
        changeIdentity(IdentityType.STUDENT, IdentityType.TEACHER);
        verify(profiles).update(isNull(), argThat(update -> {
            String set = update.getSqlSet();
            return set.contains("major") && set.contains("class_name") && set.contains("enrollment_year")
                    && set.contains("degree_level") && update.getSqlSegment().contains("user_id =");
        }));
    }

    private void changeIdentity(IdentityType from, IdentityType to) {
        UserEntity user = UserEntity.builder().userId(1L).identityType(from).build();
        when(users.selectById(1L)).thenReturn(user);
        UserInfoAdminUpdateRequest request = new UserInfoAdminUpdateRequest();
        request.setUserId(1L);
        request.setIdentityType(to);
        service.updateUserInfoAdmin(request);
        verify(users).updateById(user);
        assertEquals(to, user.getIdentityType());
        verify(sessions).deleteSessionsByUserId(1L);
    }
}
