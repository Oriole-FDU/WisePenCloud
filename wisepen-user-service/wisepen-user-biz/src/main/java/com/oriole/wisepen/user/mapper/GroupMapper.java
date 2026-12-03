package com.oriole.wisepen.user.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.oriole.wisepen.user.domain.entity.GroupEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface GroupMapper extends BaseMapper<GroupEntity> {
    default GroupEntity lockById(Long groupId) {
        return selectOne(new LambdaQueryWrapper<GroupEntity>()
                .eq(GroupEntity::getGroupId, groupId).last("FOR UPDATE"));
    }
}