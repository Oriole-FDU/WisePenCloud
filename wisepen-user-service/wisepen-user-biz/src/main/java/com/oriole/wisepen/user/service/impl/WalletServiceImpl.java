package com.oriole.wisepen.user.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.json.JSONUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.CollectionUtils;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.oriole.wisepen.common.core.domain.PageR;
import com.oriole.wisepen.resource.feign.RemoteResourceService;
import com.oriole.wisepen.system.api.domain.mq.ClientEventMeta;
import com.oriole.wisepen.system.api.enums.ClientEventType;
import com.oriole.wisepen.system.api.enums.GroupWalletChangeType;
import com.oriole.wisepen.system.api.enums.UserWalletChangeType;
import com.oriole.wisepen.user.api.config.UserProperties;
import com.oriole.wisepen.user.api.domain.base.UserDisplayBase;
import com.oriole.wisepen.user.api.domain.dto.req.WalletSettleCoinTradeRequest;
import com.oriole.wisepen.user.api.domain.dto.req.WalletTransferTokenRequest;
import com.oriole.wisepen.user.api.enums.*;
import com.oriole.wisepen.common.core.domain.enums.GroupRoleType;
import com.oriole.wisepen.common.core.domain.enums.GroupType;
import com.oriole.wisepen.common.core.exception.ServiceException;
import com.oriole.wisepen.user.api.domain.dto.req.GroupMemberTokenLimitUpdateRequest;
import com.oriole.wisepen.user.api.domain.dto.res.GroupMemberTokenDetailResponse;
import com.oriole.wisepen.user.api.domain.dto.res.WalletDetailResponse;
import com.oriole.wisepen.user.api.domain.dto.res.WalletTransactionRecordResponse;
import com.oriole.wisepen.user.api.domain.mq.TokenConsumptionMessage;
import com.oriole.wisepen.user.cache.RedisCacheManager;
import com.oriole.wisepen.user.domain.entity.*;
import com.oriole.wisepen.user.event.GroupTokenConsumeEvent;
import com.oriole.wisepen.user.exception.UserError;
import com.oriole.wisepen.user.mapper.*;
import com.oriole.wisepen.user.mq.UserClientEventPublisher;
import com.oriole.wisepen.user.service.IDisplayService;
import com.oriole.wisepen.user.service.IGroupMemberService;
import com.oriole.wisepen.user.service.IWalletService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class WalletServiceImpl implements IWalletService {

    private final ApplicationEventPublisher eventPublisher;

    private final IDisplayService displayService;
    private final IGroupMemberService groupMemberService;
    private final RemoteResourceService remoteResourceService;
    private final GroupMapper groupMapper;
    private final GroupMemberMapper groupMemberMapper;
    private final UserWalletsMapper userWalletsMapper;
    private final WalletTransactionRecordMapper walletTransactionRecordMapper;
    private final TokenVoucherMapper tokenVoucherMapper;

    private final RedisCacheManager redisCacheManager;
    private final UserProperties userProperties;
    private final UserClientEventPublisher clientEventPublisher;

    @Override
    // 消费Token
    public void consumptionToken(TokenConsumptionMessage message) {
        LambdaQueryWrapper<WalletTransactionRecordEntity> wrapper = new LambdaQueryWrapper<WalletTransactionRecordEntity>().eq(
                WalletTransactionRecordEntity::getTraceId, message.getTraceId());
        // 存在任一流水即表示该 traceId 已处理
        if (walletTransactionRecordMapper.selectCount(wrapper) > 0) return;

        Long userId = message.getUserId();
        Long preferredGroupId = message.getPreferredGroupId();

        Integer tokenBill = message.getBillableTokens();
        Map<String, Object> billingDetail = message.getBillingDetail();
        if (tokenBill == null) {
            log.error("token consumption event discarded because billableTokens is null. traceId={} userId={} preferredGroupId={} billingDetail={}",
                    message.getTraceId(), userId, preferredGroupId, JSONUtil.toJsonStr(billingDetail));
            return;
        }

        // AI 服务已按实际 Provider 归属计算可扣费用量；用户自带 Provider 和免费官方模型只记用量，不进入钱包扣费
        String billMeta = buildTokenBillMeta(tokenBill, billingDetail);
        String billingDetailJson = billingDetail == null ? null : JSONUtil.toJsonStr(billingDetail);

        if (tokenBill <= 0) {
            // 仅记录交易
            WalletTransactionRecordEntity record = WalletTransactionRecordEntity.builder()
                    .traceId(message.getTraceId())
                    .payerId(userId).payerType(WalletPayerType.USER)
                    .count(message.getUsageTokens()) // 记录值是 UsageTokens
                    .walletTransactionType(WalletTransactionType.ONLY_RECORD_META) // 零交易
                    .walletBusinessType(WalletBusinessType.TOKEN)
                    .operatorId(userId)
                    .meta(billMeta)
                    .billingDetail(billingDetailJson).build();
            walletTransactionRecordMapper.insert(record);
            return;
        }

        // 获取可支付小组候选
        List<Long> billingGroupIds = resolveBillingGroupIds(userId, message.getResourceId(), preferredGroupId);

        // 尝试支付
        for (Long billingGroupId : billingGroupIds) {
            tokenBill = this.updateGroupMemberTokenUsed(
                    billingGroupId, userId, message.getTraceId(), tokenBill, billMeta, billingDetailJson
            );
            if (tokenBill == 0) {
                break; // 直到完全支付清所有账单为止
            }
        }

        // 即个人账单，或组内未能支付全部账单
        if (tokenBill > 0) {
            // 从个人侧扣除
            this.updateUserTokenUsed(userId, message.getTraceId(), tokenBill, billMeta, billingDetailJson);
        }
    }

    private List<Long> resolveBillingGroupIds(Long userId, String resourceId, Long preferredGroupId) {
        List<Long> orderedGroupIds = new ArrayList<>();
        if (preferredGroupId != null) {
            orderedGroupIds.add(preferredGroupId);
        }

        // 获取用户当前有效的 AI 计费小组顺序
        orderedGroupIds.addAll(groupMemberService.listAiBillingGroupOrder(userId));
        orderedGroupIds = new ArrayList<>(new LinkedHashSet<>(orderedGroupIds));
        if (orderedGroupIds.isEmpty()) return Collections.emptyList();

        // 列出这些小组的用户身份
        List<GroupMemberEntity> memberships = groupMemberMapper.selectList(
                new LambdaQueryWrapper<GroupMemberEntity>()
                        .eq(GroupMemberEntity::getUserId, userId)
                        .in(GroupMemberEntity::getGroupId, orderedGroupIds)
        );

        Map<Long, GroupMemberEntity> membershipByGroupId = memberships.stream()
                .collect(Collectors.toMap(GroupMemberEntity::getGroupId, member -> member));

        // 列出这些小组的配置信息
        Map<Long, GroupEntity> groupById = groupMapper.selectBatchIds(membershipByGroupId.keySet()).stream()
                .collect(Collectors.toMap(GroupEntity::getGroupId, group -> group));

        Set<Long> approvedGroupIds = Collections.emptySet();
        if (resourceId != null && !resourceId.isBlank()) {
            // 列出当前资源（Agent）可支付账单的全部小组
            List<String> approvedIds = remoteResourceService.listAiBillingApprovedGroupIds(resourceId).getData();
            if (approvedIds != null && !approvedIds.isEmpty()) {
                approvedGroupIds = approvedIds.stream().map(Long::valueOf).collect(Collectors.toSet());
            }
        }

        List<Long> billableGroupIds = new ArrayList<>();
        for (Long groupId : orderedGroupIds) {
            GroupMemberEntity member = membershipByGroupId.get(groupId);
            GroupEntity group = groupById.get(groupId);
            if (member == null || group == null) continue;

            AiBillingPolicy policy = Objects.requireNonNullElse(
                    group.getAiBillingPolicy(), AiBillingPolicy.REVIEW_REQUIRED
            );
            // 小组禁用了支付，跳过
            if (policy == AiBillingPolicy.DISABLED) continue;

            GroupRoleType role = member.getRole();
            // 是否可用此小组支付
            boolean billingAuthorized = role == GroupRoleType.OWNER
                    || role == GroupRoleType.ADMIN // 是所有者或管理员
                    || policy == AiBillingPolicy.FREE // 自由支付
                    || approvedGroupIds.contains(groupId); // 非自由支付但当前资源已被许可支付

            // 不能使用当前小组支付，跳过
            if (!billingAuthorized) {
                continue;
            }

            // 检查成员余额是否可以支付
            int memberBalance = Math.max(
                    Objects.requireNonNullElse(member.getTokenLimit(), 0)
                            - Objects.requireNonNullElse(member.getTokenUsed(), 0),
                    0
            );
            int groupBalance = Math.max(Objects.requireNonNullElse(group.getTokenBalance(), 0), 0);
            if (memberBalance > 0 && groupBalance > 0) {
                billableGroupIds.add(groupId); // 只有成员余额和小组余额同时大于0时，才能纳入候选
            }
        }
        return billableGroupIds;
    }

    private static String buildTokenBillMeta(Integer billableTokens, Map<String, Object> billingDetail) {
        int inputTokens = billingDetail != null && billingDetail.get("inputTokens") instanceof Number
                ? ((Number) billingDetail.get("inputTokens")).intValue() : 0;
        int cachedInputTokens = billingDetail != null && billingDetail.get("cachedInputTokens") instanceof Number
                ? ((Number) billingDetail.get("cachedInputTokens")).intValue() : 0;
        int outputTokens = billingDetail != null && billingDetail.get("outputTokens") instanceof Number
                ? ((Number) billingDetail.get("outputTokens")).intValue() : 0;

        int uncachedInputTokens = Math.max(inputTokens - cachedInputTokens, 0);

        String inputBillingRatio = billingDetail != null && billingDetail.get("inputBillingRatio") != null
                ? String.valueOf(billingDetail.get("inputBillingRatio"))
                : "n/a";
        String cachedInputBillingRatio = billingDetail != null && billingDetail.get("cachedInputBillingRatio") != null
                ? String.valueOf(billingDetail.get("cachedInputBillingRatio"))
                : "n/a";
        String outputBillingRatio = billingDetail != null && billingDetail.get("outputBillingRatio") != null
                ? String.valueOf(billingDetail.get("outputBillingRatio"))
                : "n/a";

        return "%s | %s(%s) | Billable: %d Tokens | Uncached Input: %d x%s, Cached Input: %d x%s, Output: %d x%s".formatted(
                billingDetail.get("modelName"),
                billingDetail.get("providerName"),
                billingDetail.get("providerScope"),
                billableTokens,
                uncachedInputTokens,
                inputBillingRatio,
                cachedInputTokens,
                cachedInputBillingRatio,
                outputTokens,
                outputBillingRatio
        );
    }

    @Override
    // 改变小组 Token 余额
    public void changeGroupTokenBalance(Long groupId, Long operator, Integer changedToken, WalletTransactionType type, String Meta) {
        GroupEntity group = groupMapper.selectById(groupId);
        if (group == null) {
            throw new ServiceException(UserError.GROUP_NOT_EXIST);
        }

        if (GroupType.NORMAL_GROUP.equals(group.getGroupType())) {
            throw new ServiceException(UserError.CANNOT_CONFIGURE_GROUP_WALLET_QUOTA);
        }

        LambdaUpdateWrapper<GroupEntity> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(GroupEntity::getGroupId, groupId)
                .setSql("token_balance = token_balance + " + changedToken);

        // 记录日志
        WalletTransactionRecordEntity record = WalletTransactionRecordEntity.builder()
                .traceId(IdUtil.randomUUID())
                .payerId(groupId)
                .payerType(WalletPayerType.GROUP)
                .count(changedToken)
                .walletBusinessType(WalletBusinessType.TOKEN)
                .walletTransactionType(type).operatorId(operator).meta(Meta).build();
        walletTransactionRecordMapper.insert(record);

        groupMapper.update(null, wrapper);
        publishGroupWalletChanged(groupId, GroupWalletChangeType.BALANCE_CHANGED, null);
    }

    @Override
    // 改变个人 Token 余额
    public void changeUserTokenBalance(Long userId, Long operator, String traceId, Integer changedToken, WalletTransactionType type, String Meta) {
        UserWalletEntity walletEntity = userWalletsMapper.selectById(userId);

        LambdaUpdateWrapper<UserWalletEntity> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(UserWalletEntity::getUserId, userId)
                .setSql("token_balance = token_balance + " + changedToken);

        // 记录日志
        if (traceId == null) traceId = IdUtil.randomUUID();
        WalletTransactionRecordEntity record = WalletTransactionRecordEntity.builder()
                .traceId(traceId)
                .payerId(userId).payerType(WalletPayerType.USER)
                .count(changedToken)
                .walletBusinessType(WalletBusinessType.TOKEN)
                .walletTransactionType(type).operatorId(operator).meta(Meta).build();
        walletTransactionRecordMapper.insert(record);

        userWalletsMapper.update(null, wrapper);
        int updatedBalance = walletEntity.getTokenBalance() + changedToken;
        if (updatedBalance >= 0) {
            redisCacheManager.unblockUserChat(userId);
        } else if (updatedBalance <= -userProperties.getAiDebt().getHardLimitTokens()) {
            redisCacheManager.blockUserChat(userId);
        }
        publishUserWalletChanged(userId, UserWalletChangeType.BALANCE_CHANGED);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    // 更新组成员 Token 配额
    public void updateGroupMemberTokenLimit(GroupMemberTokenLimitUpdateRequest req) {
        GroupEntity group = groupMapper.selectById(req.getGroupId());
        if (group == null) throw new ServiceException(UserError.GROUP_NOT_EXIST);

        if (GroupType.NORMAL_GROUP.equals(group.getGroupType())) {
            throw new ServiceException(UserError.CANNOT_CONFIGURE_GROUP_WALLET_QUOTA);
        }

        // 批量更新额度，并防降额击穿
        LambdaUpdateWrapper<GroupMemberEntity> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(GroupMemberEntity::getGroupId, req.getGroupId())
                .in(GroupMemberEntity::getUserId, req.getTargetUserIds())
                // 新给定的上限，绝对不能小于该用户已经用掉的额度
                .le(GroupMemberEntity::getTokenUsed, req.getNewTokenLimit())
                .set(GroupMemberEntity::getTokenLimit, req.getNewTokenLimit());

        int rows = groupMemberMapper.update(null, wrapper);

        if (rows == 0) {
            throw new ServiceException(UserError.WALLET_TOKEN_LIMIT_BELOW_USED);
        }
        publishGroupWalletChanged(req.getGroupId(), GroupWalletChangeType.MEMBER_TOKEN_LIMIT_CHANGED, null);
        req.getTargetUserIds().forEach(userId ->
                publishUserWalletChanged(userId, UserWalletChangeType.GROUP_TOKEN_LIMIT_CHANGED));
    }

    @Override
    // 更新组 Token 用量
    public void updateGroupTokenUsed(Long groupId, Integer usedToken) {
        LambdaUpdateWrapper<GroupEntity> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(GroupEntity::getGroupId, groupId)
                .setSql("token_used = token_used + " + usedToken)
                .setSql("token_balance = token_balance - " + usedToken);

        groupMapper.update(null, wrapper);
        // 用量递增与余额倒削是同一动作的两个结果，分别通知两个变化点
        publishGroupWalletChanged(groupId, GroupWalletChangeType.BALANCE_CHANGED, null);
        publishGroupWalletChanged(groupId, GroupWalletChangeType.USAGE_CHANGED, null);
    }

    @EventListener
    public void handleGroupTokenConsumeEvent(GroupTokenConsumeEvent event) {
        this.updateGroupTokenUsed(event.getGroupId(), event.getUsedToken());
    }


    @Override
    // 更新组成员 Token 用量
    public Integer updateGroupMemberTokenUsed(Long groupId, Long userId, String traceId, Integer tokenBill, String billMeta, String billingDetail) {
        // 查询组成员最新额度消耗情况
        LambdaQueryWrapper<GroupMemberEntity> queryWrapper = new LambdaQueryWrapper<>();
        queryWrapper.eq(GroupMemberEntity::getGroupId, groupId)
                .eq(GroupMemberEntity::getUserId, userId);
        GroupMemberEntity member = groupMemberMapper.selectOne(queryWrapper);

        GroupEntity group = groupMapper.selectById(groupId);
        if (member == null || group == null) return tokenBill;

        // 组员余额
        int memberBalance = Math.max(
                Objects.requireNonNullElse(member.getTokenLimit(), 0)
                        - Objects.requireNonNullElse(member.getTokenUsed(), 0),
                0
        );
        // 小组余额
        int groupBalance = Math.max(Objects.requireNonNullElse(group.getTokenBalance(), 0), 0);

        // 小组支付的账单（应付账单、小组余额、个人余额取最小值）
        int groupPayment = Math.min(tokenBill, Math.min(memberBalance, groupBalance));
        if (groupPayment <= 0) { // 小组支付为 0 ，直接返回全部账单
            return tokenBill;
        }
        // 剩余未支付部分
        int overageTokenBill = tokenBill - groupPayment;

        // 联动扣除群组大盘资金池
        eventPublisher.publishEvent(new GroupTokenConsumeEvent(this, groupId, groupPayment));

        // 累计组成员的组内用量
        UpdateWrapper<GroupMemberEntity> wrapper = new UpdateWrapper<>();
        wrapper.eq("group_id", groupId)
                .eq("user_id", userId)
                .setSql("token_used = token_used + " + groupPayment);
        groupMemberMapper.update(null, wrapper);

        // 记录交易
        WalletTransactionRecordEntity record = WalletTransactionRecordEntity.builder()
                .traceId(traceId)
                .payerId(groupId).payerType(WalletPayerType.GROUP)
                .count(groupPayment)
                .walletTransactionType(WalletTransactionType.SPEND)
                .walletBusinessType(WalletBusinessType.TOKEN)
                .operatorId(userId)
                .meta(billMeta)
                .billingDetail(billingDetail).build();
        walletTransactionRecordMapper.insert(record);
        publishGroupWalletChanged(groupId, GroupWalletChangeType.MEMBER_TOKEN_USAGE_CHANGED, userId);
        publishUserWalletChanged(userId, UserWalletChangeType.GROUP_TOKEN_USAGE_CHANGED);
        return overageTokenBill;
    }

    @Override
    // 更新个人 Token 用量
    public void updateUserTokenUsed(Long userId, String traceId, Integer tokenBill, String billMeta, String billingDetail) {
        // 个人允许小额透支，因此不事先检查余量
        UpdateWrapper<UserWalletEntity> wrapper = new UpdateWrapper<>();
        wrapper.eq("user_id", userId)
                .setSql("token_used = token_used + " + tokenBill)
                .setSql("token_balance = token_balance - " + tokenBill);

        userWalletsMapper.update(null, wrapper);

        UserWalletEntity walletEntity = userWalletsMapper.selectById(userId);
        int aiDebtHardLimitTokens = userProperties.getAiDebt().getHardLimitTokens();
        if (walletEntity != null && walletEntity.getTokenBalance() <= -aiDebtHardLimitTokens) {
            redisCacheManager.blockUserChat(userId);
            log.warn("user AI blocked by token debt. userId={} tokenBalance={} debtHardLimit={}",
                    userId, walletEntity.getTokenBalance(), aiDebtHardLimitTokens);
        }

        // 记录交易
        WalletTransactionRecordEntity record = WalletTransactionRecordEntity.builder()
                .traceId(traceId)
                .payerId(userId).payerType(WalletPayerType.USER)
                .count(tokenBill).walletTransactionType(WalletTransactionType.SPEND)
                .walletBusinessType(WalletBusinessType.TOKEN)
                .operatorId(userId)
                .meta(billMeta)
                .billingDetail(billingDetail).build();
        walletTransactionRecordMapper.insert(record);
        publishUserWalletChanged(userId, UserWalletChangeType.BALANCE_CHANGED);
    }

    @Override
    public void transferTokenBetweenGroupAndUser(Long userId, WalletTransferTokenRequest req) {
        this.transferTokenBetweenGroupAndUser(userId, req.getGroupId(), req.getTokenCount(), req.getTokenTransferType());
    }

    @Override
    public void transferTokenBetweenGroupAndUser(Long userId, Long groupId, Integer tokenCount, TokenTransferType tokenTransferType) {
        GroupEntity groupEntity = groupMapper.selectById(groupId);
        UserWalletEntity userWalletEntity = userWalletsMapper.selectById(userId);

        if (GroupType.ADVANCED_GROUP != groupEntity.getGroupType()) {
            throw new ServiceException(UserError.CANNOT_CONFIGURE_GROUP_WALLET_QUOTA);
        }

        switch (tokenTransferType) {
            case GROUP_INFLOW:
                if (userWalletEntity.getTokenBalance() < tokenCount) throw new ServiceException(UserError.WALLET_TOKEN_LIMIT_BELOW_USED);
                this.changeUserTokenBalance(userId, userId, null, -tokenCount, WalletTransactionType.TRANSFER_OUT, null);
                this.changeGroupTokenBalance(groupId, userId, tokenCount, WalletTransactionType.TRANSFER_IN, null);
                break;
            case USER_INFLOW:
                if (groupEntity.getTokenBalance() < tokenCount) throw new ServiceException(UserError.WALLET_TOKEN_LIMIT_BELOW_USED);
                this.changeUserTokenBalance(userId, userId, null, tokenCount, WalletTransactionType.TRANSFER_IN, null);
                this.changeGroupTokenBalance(groupId, userId, -tokenCount, WalletTransactionType.TRANSFER_OUT, null);
                break;
        }
    }

    @Override
    public void redeemVoucher(Long userId, String voucherCode) {
        LambdaQueryWrapper<TokenVoucherEntity> wrapper =
                new LambdaQueryWrapper<TokenVoucherEntity>().eq(TokenVoucherEntity::getCode, voucherCode);
        TokenVoucherEntity voucher = tokenVoucherMapper.selectOne(wrapper);

        // 兑换券不存在
        if (voucher == null) throw new ServiceException(UserError.WALLET_VOUCHER_NOT_FOUND);
        // 兑换券已被使用
        if (voucher.getStatus() == VoucherStatus.USED) throw new ServiceException(UserError.WALLET_VOUCHER_INVALID);
        // 兑换券已过期
        if (voucher.getExpireTime() != null && !LocalDateTime.now().isBefore(voucher.getExpireTime())) throw new ServiceException(UserError.WALLET_VOUCHER_EXPIRED);

        String voucherCodeMasked = "****-****-****-" + voucherCode.substring(voucherCode.length() - 4);
        // 先消费 Voucher
        int row = tokenVoucherMapper.update(
                null,
                new LambdaUpdateWrapper<TokenVoucherEntity>()
                        .eq(TokenVoucherEntity::getVoucherId, voucher.getVoucherId())
                        .eq(TokenVoucherEntity::getStatus, VoucherStatus.UNUSED)
                        .set(TokenVoucherEntity::getStatus, VoucherStatus.USED)
        );
        if (row == 0) {
            // 未能成功消费，可能已被使用
            throw new ServiceException(UserError.WALLET_VOUCHER_INVALID);
        }
        // 执行充值
        this.changeUserTokenBalance(userId, userId, null, voucher.getAmount(), WalletTransactionType.REFILL, voucherCodeMasked);
    }

    @Override
    public PageR<WalletTransactionRecordResponse> listTransactions(
            WalletPayerType payerType,
            Long payerId,
            List<WalletTransactionType> walletTransactionTypes,
            WalletBusinessType walletBusinessType,
            Integer page, Integer size
    ) {
        Page<WalletTransactionRecordEntity> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<WalletTransactionRecordEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(WalletTransactionRecordEntity::getPayerId, payerId)
                .eq(WalletTransactionRecordEntity::getPayerType, payerType)
                .eq(walletBusinessType != null, WalletTransactionRecordEntity::getWalletBusinessType, walletBusinessType)
                .in(!CollectionUtils.isEmpty(walletTransactionTypes), WalletTransactionRecordEntity::getWalletTransactionType, walletTransactionTypes)
                .orderByDesc(WalletTransactionRecordEntity::getCreateTime);

        IPage<WalletTransactionRecordEntity> transactionPage = walletTransactionRecordMapper.selectPage(pageParam, wrapper);

        PageR<WalletTransactionRecordResponse> pageR = new PageR<>(transactionPage.getTotal(), page, size);
        if (CollectionUtils.isEmpty(transactionPage.getRecords())) {
            return pageR;
        }

        // 提取所有不为空的 operatorId，去重收集到 Set 中
        Set<Long> operatorIds = transactionPage.getRecords().stream()
                .map(WalletTransactionRecordEntity::getOperatorId)
                .filter(Objects::nonNull) // 防御性编程：过滤掉为 null 的 ID
                .collect(Collectors.toSet());

        // 批量查询用户信息
        Map<Long, UserDisplayBase> operatorInfoMap = operatorIds.isEmpty() ?
                Collections.emptyMap() :
                displayService.getUserDisplayInfoByIds(operatorIds);

        // 遍历组装返回值
        List<WalletTransactionRecordResponse> records = transactionPage.getRecords().stream()
                .map(record -> {
                    WalletTransactionRecordResponse response = BeanUtil.copyProperties(record, WalletTransactionRecordResponse.class);
                    if (record.getOperatorId() != null) {
                        response.setOperatorDisplay(operatorInfoMap.get(record.getOperatorId()));
                    }
                    return response;
                })
                .collect(Collectors.toList());
        pageR.addAll(records);
        return pageR;
    }


    @Override
    public WalletDetailResponse getUserWalletInfo(Long userId) {
        UserWalletEntity userWallet = userWalletsMapper.selectById(userId);
        return BeanUtil.copyProperties(userWallet, WalletDetailResponse.class);
    }

    @Override
    public PageR<GroupMemberTokenDetailResponse> getAllGroupTokenInfoByUserId(Long userId, Integer page, Integer size) {
        Page<GroupMemberEntity> pageParam = new Page<>(page, size);
        LambdaQueryWrapper<GroupMemberEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(GroupMemberEntity::getUserId, userId)
                .orderByAsc(GroupMemberEntity::getRole)
                .orderByDesc(GroupMemberEntity::getJoinTime);
        IPage<GroupMemberEntity> memberPage = groupMemberMapper.selectPage(pageParam, wrapper);

        List<Long> groupIds = memberPage.getRecords().stream()
                .map(GroupMemberEntity::getGroupId)
                .collect(Collectors.toList());
        PageR<GroupMemberTokenDetailResponse> pageR = new PageR<>(memberPage.getTotal(), page, size);
        if (groupIds.isEmpty()) {
            return pageR;
        }

        Map<Long, GroupEntity> groupEntityMap = groupMapper.selectBatchIds(groupIds).stream()
                .collect(Collectors.toMap(GroupEntity::getGroupId, group -> group));

        List<GroupMemberTokenDetailResponse> records = memberPage.getRecords().stream().map(memberEntity -> {
            GroupMemberTokenDetailResponse resp = BeanUtil.copyProperties(memberEntity, GroupMemberTokenDetailResponse.class);
            resp.setGroupDisplayBase(groupEntityMap.get(memberEntity.getGroupId()));
            return resp;
        }).collect(Collectors.toList());

        pageR.addAll(records);
        return pageR;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void changeCoinBalance(Long userId, Long operatorId, String traceId, Integer changedCoin, WalletTransactionType type, String meta) {
        LambdaUpdateWrapper<UserWalletEntity> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(UserWalletEntity::getUserId, userId);
        if (changedCoin < 0) {
            // 扣减余额必须在 SQL 条件中完成，避免并发下余额被扣成负数。
            wrapper.ge(UserWalletEntity::getCoinBalance, -changedCoin);
        }
        wrapper.setSql("coin_balance = coin_balance + " + changedCoin);

        int affectedRows = userWalletsMapper.update(null, wrapper);
        if (affectedRows == 0) {
            if (changedCoin < 0) throw new ServiceException(UserError.WALLET_COIN_INSUFFICIENT);
            throw new ServiceException(UserError.WALLET_COIN_CHANGE_FAILED);
        }

        // 记录日志
        WalletTransactionRecordEntity record = WalletTransactionRecordEntity.builder()
                .traceId(traceId)
                .payerId(userId).payerType(WalletPayerType.USER)
                .count(changedCoin)
                .walletTransactionType(type)
                .walletBusinessType(WalletBusinessType.COIN)
                .operatorId(operatorId).meta(meta).build();
        walletTransactionRecordMapper.insert(record);
        publishUserWalletChanged(userId, UserWalletChangeType.BALANCE_CHANGED);
    }

    private void publishUserWalletChanged(Long userId, UserWalletChangeType changeType) {
        clientEventPublisher.publish(ClientEventType.USER_WALLET_CHANGED, userId.toString(),
                ClientEventMeta.UserWalletChanged.builder().changeType(changeType).build());
    }

    private void publishGroupWalletChanged(Long groupId, GroupWalletChangeType changeType, Long memberUserId) {
        clientEventPublisher.publish(ClientEventType.GROUP_WALLET_CHANGED, groupId.toString(),
                ClientEventMeta.GroupWalletChanged.builder().changeType(changeType).memberUserId(memberUserId == null ? null : memberUserId.toString()).build());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void settleCoinTrade(WalletSettleCoinTradeRequest req) {
        LambdaQueryWrapper<WalletTransactionRecordEntity> wrapper = new LambdaQueryWrapper<WalletTransactionRecordEntity>().eq(
                WalletTransactionRecordEntity::getTraceId, req.getTraceId());
        // 避免重复处理业务
        if (walletTransactionRecordMapper.selectOne(wrapper) != null) {
            return;
        }
        // 必须先扣除再增加，防止无法扣费
        // 操作者均为交易发起人
        this.changeCoinBalance(req.getBuyerId(), req.getBuyerId(), req.getTraceId(), -req.getPrice(), WalletTransactionType.SPEND, req.getMeta());
        this.changeCoinBalance(req.getSellerId(), req.getBuyerId(), req.getTraceId(), req.getPrice(), WalletTransactionType.INCOME, req.getMeta());
    }
}
