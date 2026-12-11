package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hjl.oj.chat.ChatCards;
import com.hjl.oj.chat.ChatEmoji;
import com.hjl.oj.chat.ChatImages;
import com.hjl.oj.chat.ChatProperties;
import com.hjl.oj.chat.ChatRateLimiter;
import com.hjl.oj.chat.ChatRestrictions;
import com.hjl.oj.chat.ChatRules;
import com.hjl.oj.chat.ChatStickers;
import com.hjl.oj.chat.SensitiveWordFilter;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.mapper.ChatConversationMapper;
import com.hjl.oj.mapper.ChatMemberMapper;
import com.hjl.oj.mapper.ChatMessageMapper;
import com.hjl.oj.mapper.ChatReactionMapper;
import com.hjl.oj.model.dto.chat.ChatConversationUpdateRequest;
import com.hjl.oj.model.dto.chat.ChatSendRequest;
import com.hjl.oj.model.dto.chat.ConversationUnreadRow;
import com.hjl.oj.model.dto.chat.UnreadRange;
import com.hjl.oj.model.entity.ChatConversation;
import com.hjl.oj.model.entity.ChatMember;
import com.hjl.oj.model.entity.ChatMessage;
import com.hjl.oj.model.entity.ChatReaction;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.Image;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ChatCardTypeEnum;
import com.hjl.oj.model.enums.ChatMessageTypeEnum;
import com.hjl.oj.model.enums.MessagePermissionEnum;
import com.hjl.oj.model.vo.ChatCardVO;
import com.hjl.oj.model.vo.ChatImageVO;
import com.hjl.oj.model.vo.ChatMessageVO;
import com.hjl.oj.model.vo.ChatReactionVO;
import com.hjl.oj.model.vo.ChatUnreadVO;
import com.hjl.oj.model.vo.ChatUserVO;
import com.hjl.oj.model.vo.ConversationVO;
import com.hjl.oj.realtime.RealtimeEvents;
import com.hjl.oj.realtime.RealtimeHub;
import com.hjl.oj.service.ChatCardService;
import com.hjl.oj.service.ChatService;
import com.hjl.oj.service.ContentShareService;
import com.hjl.oj.service.NotificationService;
import com.hjl.oj.service.RelationService;
import com.hjl.oj.service.UserService;
import jakarta.annotation.Resource;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ChatServiceImpl implements ChatService {

    private static final int DEFAULT_PAGE_SIZE = 30;

    private static final int MAX_PAGE_SIZE = 50;

    private static final int MAX_CLIENT_ID_LENGTH = 64;

    /**
     * 置顶的在前；其余按最后一条消息的时间，新的在前
     */
    private static final Comparator<ConversationVO> CONVERSATION_ORDER = Comparator
            .comparing((ConversationVO vo) -> !Boolean.TRUE.equals(vo.getPinned()))
            .thenComparing(ConversationVO::getLastMessageTime, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(ConversationVO::getId, Comparator.reverseOrder());

    @Resource
    private ChatConversationMapper conversationMapper;

    @Resource
    private ChatMemberMapper memberMapper;

    @Resource
    private ChatMessageMapper messageMapper;

    @Resource
    private RelationService relationService;

    @Resource
    private UserService userService;

    @Resource
    private RealtimeHub realtimeHub;

    @Resource
    private ChatRateLimiter rateLimiter;

    @Resource
    private SensitiveWordFilter sensitiveWordFilter;

    @Resource
    private ChatProperties chatProperties;

    @Resource
    private ChatCardService chatCardService;

    @Resource
    private ContentShareService contentShareService;

    @Resource
    private ChatReactionMapper reactionMapper;

    @Resource
    private ChatRestrictions chatRestrictions;

    @Resource
    private NotificationService notificationService;

    @Resource
    private ChatImages chatImages;

    // region 会话

    @Override
    public List<ConversationVO> listConversations(User loginUser) {
        List<ConversationVO> list = buildConversations(loginUser.getId(), visibleMembers(loginUser.getId()));
        list.sort(CONVERSATION_ORDER);
        int max = chatProperties.getMaxConversations();
        return list.size() > max ? new ArrayList<>(list.subList(0, max)) : list;
    }

    @Override
    public ConversationVO getConversation(long conversationId, User loginUser) {
        ChatMember mine = requireMember(conversationId, loginUser.getId());
        List<ConversationVO> list = buildConversations(loginUser.getId(), List.of(mine));
        ThrowUtils.throwIf(list.isEmpty(), ErrorCode.NOT_FOUND_ERROR, "会话不存在");
        return list.get(0);
    }

    @Override
    public ConversationVO openConversation(long peerId, User loginUser) {
        long me = loginUser.getId();
        ThrowUtils.throwIf(peerId == me, ErrorCode.PARAMS_ERROR, "不能和自己聊天");
        ThrowUtils.throwIf(userService.getById(peerId) == null, ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        ChatConversation conversation = ensureConversation(me, peerId);
        ChatMember mine = ensureMember(conversation.getId(), me, peerId, false);
        // 删掉了、标为完成了的，主动去聊就回到列表
        if (flag(mine.getHidden()) || nz(mine.getDoneId()) > 0) {
            memberMapper.update(null, new UpdateWrapper<ChatMember>().eq("id", mine.getId())
                    .set("hidden", 0).set("doneId", 0));
            mine.setHidden(0);
            mine.setDoneId(0L);
        }
        // 对方那边先建好、先藏着：我发了消息才出现在他的列表里
        ensureMember(conversation.getId(), peerId, me, true);
        return buildConversations(me, List.of(mine)).get(0);
    }

    @Override
    public boolean updateConversation(ChatConversationUpdateRequest request, User loginUser) {
        ThrowUtils.throwIf(request == null || request.getConversationId() == null, ErrorCode.PARAMS_ERROR);
        ChatMember mine = requireMember(request.getConversationId(), loginUser.getId());
        if (request.getPinned() == null && request.getMuted() == null && request.getDone() == null) {
            return true;
        }
        UpdateWrapper<ChatMember> update = new UpdateWrapper<ChatMember>().eq("id", mine.getId());
        if (request.getPinned() != null) {
            update.set("pinned", request.getPinned() ? 1 : 0);
        }
        if (request.getMuted() != null) {
            update.set("muted", request.getMuted() ? 1 : 0);
        }
        if (Boolean.TRUE.equals(request.getDone())) {
            // 记下现在的最后一条（还没有消息时记 1）：来了更新的消息就不算完成；标完成的同时读完
            ChatConversation conversation = conversationMapper.selectById(mine.getConversationId());
            long last = conversation == null ? 0 : nz(conversation.getLastMessageId());
            update.set("doneId", Math.max(last, 1L))
                    .set("lastReadId", Math.max(nz(mine.getLastReadId()), last));
        } else if (Boolean.FALSE.equals(request.getDone())) {
            update.set("doneId", 0);
        }
        memberMapper.update(null, update);
        publishConversationChanged(loginUser.getId(), request.getConversationId());
        return true;
    }

    @Override
    public boolean deleteConversation(long conversationId, User loginUser) {
        ChatMember mine = requireMember(conversationId, loginUser.getId());
        ChatConversation conversation = conversationMapper.selectById(conversationId);
        long last = conversation == null ? 0 : nz(conversation.getLastMessageId());
        memberMapper.update(null, new UpdateWrapper<ChatMember>().eq("id", mine.getId())
                .set("hidden", 1)
                .set("pinned", 0)
                .set("clearedId", Math.max(nz(mine.getClearedId()), last))
                .set("lastReadId", Math.max(nz(mine.getLastReadId()), last)));
        publishConversationChanged(loginUser.getId(), conversationId);
        return true;
    }

    // endregion

    // region 消息

    @Override
    public List<ChatMessageVO> listMessages(long conversationId, Long beforeId, Long afterId, Integer limit,
                                            User loginUser) {
        ChatMember mine = requireMember(conversationId, loginUser.getId());
        int size = limit == null ? DEFAULT_PAGE_SIZE : Math.max(1, Math.min(MAX_PAGE_SIZE, limit));
        long floor = nz(mine.getClearedId());
        QueryWrapper<ChatMessage> query = new QueryWrapper<ChatMessage>().eq("conversationId", conversationId);
        if (afterId != null) {
            query.gt("id", Math.max(afterId, floor)).orderByAsc("id").last("LIMIT " + size);
            return withCards(messageMapper.selectList(query), loginUser);
        }
        query.gt("id", floor);
        if (beforeId != null) {
            query.lt("id", beforeId);
        }
        query.orderByDesc("id").last("LIMIT " + size);
        List<ChatMessage> rows = new ArrayList<>(messageMapper.selectList(query));
        Collections.reverse(rows);
        return withCards(rows, loginUser);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ChatMessageVO sendMessage(ChatSendRequest request, User loginUser) {
        ThrowUtils.throwIf(request == null || request.getConversationId() == null, ErrorCode.PARAMS_ERROR);
        String sticker = StringUtils.trimToNull(request.getSticker());
        String imageUrl = StringUtils.trimToNull(request.getImage());
        String content = request.getContent();
        ThrowUtils.throwIf(sticker != null && imageUrl != null, ErrorCode.PARAMS_ERROR);
        if (sticker != null) {
            ThrowUtils.throwIf(!ChatStickers.isValid(sticker), ErrorCode.PARAMS_ERROR, "没有这个表情");
        } else if (imageUrl == null) {
            ThrowUtils.throwIf(content == null || content.isBlank(), ErrorCode.PARAMS_ERROR, "消息不能为空");
            checkLength(content);
        }
        String clientId = StringUtils.trimToNull(request.getClientId());
        ThrowUtils.throwIf(clientId != null && clientId.length() > MAX_CLIENT_ID_LENGTH, ErrorCode.PARAMS_ERROR);

        long me = loginUser.getId();
        // 页面重试同一条：已经存过就直接返回，不再算规则和频率
        ChatMessage saved = findByClientId(me, clientId);
        if (saved != null) {
            return toMessageVO(saved);
        }

        ChatMember mine = requireMember(request.getConversationId(), me);
        Image image = imageUrl == null ? null : chatImages.requireOwnImage(imageUrl, me);
        ChatMessage message;
        if (sticker != null) {
            message = newMessage(mine.getConversationId(), me, ChatMessageTypeEnum.STICKER, sticker);
        } else if (image != null) {
            message = newMessage(mine.getConversationId(), me, ChatMessageTypeEnum.IMAGE, ChatImages.content(image));
        } else {
            message = newMessage(mine.getConversationId(), me, ChatMessageTypeEnum.TEXT,
                    sensitiveWordFilter.mask(content));
        }
        message.setClientId(clientId);
        // 表情、图片和公开卡片一个规则：要聊起来或者是回复，第一条只能是文字
        ChatMessage stored = deliver(loginUser, mine, userService.getById(mine.getPeerId()), message,
                sticker != null || image != null ? Boolean.FALSE : null);
        if (stored != message) {
            // 同一条同时重试了两次，另一次已经存好、推过了
            return toMessageVO(stored);
        }
        if (image != null) {
            chatImages.attach(image.getId(), message.getId());
        }
        ChatMessageVO vo = toMessageVO(message);
        realtimeHub.publish(List.of(me, mine.getPeerId()), RealtimeEvents.MESSAGE, vo);
        return vo;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ChatMessageVO sendCard(long peerId, ChatCardTypeEnum type, Long cardId, String cardData, String caption,
                                  boolean grant, User loginUser) {
        ThrowUtils.throwIf(type == null, ErrorCode.PARAMS_ERROR);
        long me = loginUser.getId();
        ThrowUtils.throwIf(peerId == me, ErrorCode.PARAMS_ERROR, "不能发给自己");
        User peer = userService.getById(peerId);
        ThrowUtils.throwIf(peer == null, ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        String text = StringUtils.trimToNull(caption);
        if (text != null) {
            checkLength(text);
            text = sensitiveWordFilter.mask(text);
        }
        ChatConversation conversation = ensureConversation(me, peerId);
        ChatMember mine = ensureMember(conversation.getId(), me, peerId, false);
        ChatMessage message = newMessage(conversation.getId(), me, ChatMessageTypeEnum.CARD,
                text == null ? "" : text);
        message.setCardType(type.getValue());
        message.setCardId(cardId);
        message.setCardData(cardData);
        deliver(loginUser, mine, peer, message, type.isGrantsAccess());
        if (grant && cardId != null) {
            contentShareService.grant(type.getValue(), cardId, me, peerId);
        }
        // 卡片按看的人算（做题状态、能不能打开），两边各推各的
        ChatMessageVO vo = withCard(message, loginUser);
        realtimeHub.publish(List.of(me), RealtimeEvents.MESSAGE, vo);
        realtimeHub.publish(List.of(peerId), RealtimeEvents.MESSAGE, withCard(message, peer));
        return vo;
    }

    @Override
    public List<ChatMessageVO> listShared(long conversationId, String type, Long beforeId, Integer limit,
                                          User loginUser) {
        ChatMember mine = requireMember(conversationId, loginUser.getId());
        String cardType = StringUtils.trimToNull(type);
        ThrowUtils.throwIf(cardType != null && ChatCardTypeEnum.of(cardType) == null, ErrorCode.PARAMS_ERROR,
                "卡片类型不对");
        int size = limit == null ? DEFAULT_PAGE_SIZE : Math.max(1, Math.min(MAX_PAGE_SIZE, limit));
        QueryWrapper<ChatMessage> query = new QueryWrapper<ChatMessage>()
                .eq("conversationId", conversationId)
                .eq("type", ChatMessageTypeEnum.CARD.getValue())
                .eq("recalled", 0)
                .gt("id", nz(mine.getClearedId()))
                .eq(cardType != null, "cardType", cardType)
                .lt(beforeId != null, "id", beforeId)
                .orderByDesc("id")
                .last("LIMIT " + size);
        return withCards(messageMapper.selectList(query), loginUser);
    }

    /**
     * 按规则检查后存一条我发的消息，把会话的最后一条往后挪，更新两边的成员（我：发过了、读到这条；对方：出现在列表里）。
     * grantsAccess 不为空时不是文字（卡片、OJ 表情），多查一遍卡片的规则。页面重发撞上唯一索引时返回已经存过的那条
     *
     * @param peer         对方；账号删了是 null
     * @param grantsAccess 为空是文字；卡片是这种卡片会不会开权限（笔记、题单），OJ 表情是 false
     */
    private ChatMessage deliver(User sender, ChatMember mine, User peer, ChatMessage message, Boolean grantsAccess) {
        long me = mine.getUserId();
        long conversationId = mine.getConversationId();
        long peerId = mine.getPeerId();
        String muted = ChatRestrictions.mutedRefusal(sender);
        if (muted != null) {
            throw new BusinessException(ErrorCode.FORBIDDEN_ERROR, muted);
        }
        ChatMember peerMember = memberOf(conversationId, peerId);
        ChatRules.State state = stateOf(mine, peer, peerMember);
        if (state != ChatRules.State.FRIEND && chatRestrictions.isPaused(me)) {
            throw new BusinessException(ErrorCode.FORBIDDEN_ERROR, ChatRestrictions.PAUSED);
        }
        long greetings = state == ChatRules.State.NEW ? countRecentGreetings(me) : 0;
        ChatRules.SendCheck check = ChatRules.checkSend(state,
                peer != null && relationService.hasBlocked(peerId, me),
                peer == null ? MessagePermissionEnum.ALL : MessagePermissionEnum.of(peer.getMessagePermission()),
                greetings, chatProperties.getGreetingsPerDay());
        if (!check.allowed()) {
            throw new BusinessException(ErrorCode.FORBIDDEN_ERROR, check.refusal());
        }
        String cardRefusal = grantsAccess == null ? null : ChatRules.cardRefusal(state, grantsAccess);
        if (cardRefusal != null) {
            throw new BusinessException(ErrorCode.FORBIDDEN_ERROR, cardRefusal);
        }
        if (!rateLimiter.tryAcquire(me, chatProperties.getMessagesPerMinute())) {
            throw new BusinessException(ErrorCode.CHAT_RATE_LIMITED);
        }

        try {
            messageMapper.insert(message);
        } catch (DuplicateKeyException e) {
            ChatMessage existing = findByClientId(me, message.getClientId());
            if (existing != null) {
                return existing;
            }
            throw e;
        }
        touchConversation(conversationId, message);
        UpdateWrapper<ChatMember> mineUpdate = new UpdateWrapper<ChatMember>().eq("id", mine.getId())
                .set("hasSent", 1)
                .set("hidden", 0)
                .set("lastReadId", message.getId());
        if (check.greeting()) {
            mineUpdate.set("greetTime", message.getCreateTime());
        }
        memberMapper.update(null, mineUpdate);
        if (peerMember == null) {
            ensureMember(conversationId, peerId, me, false);
        } else if (flag(peerMember.getHidden())) {
            memberMapper.update(null, new UpdateWrapper<ChatMember>().eq("id", peerMember.getId()).set("hidden", 0));
        }
        return message;
    }

    /**
     * 会话对我来说是什么状态
     *
     * @param peer 对方；账号删了是 null
     */
    private ChatRules.State stateOf(ChatMember mine, User peer, ChatMember peerMember) {
        long me = mine.getUserId();
        long peerId = mine.getPeerId();
        return ChatRules.state(peer == null, relationService.hasBlocked(me, peerId),
                peer != null && relationService.isFriend(me, peerId), flag(mine.getHasSent()),
                peerMember != null && flag(peerMember.getHasSent()));
    }

    private void checkLength(String text) {
        int maxLength = chatProperties.getMaxMessageLength();
        ThrowUtils.throwIf(text.length() > maxLength, ErrorCode.PARAMS_ERROR, "一条消息最多 " + maxLength + " 字");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean recallMessage(long messageId, User loginUser) {
        long me = loginUser.getId();
        ChatMessage message = messageMapper.selectById(messageId);
        boolean card = message != null && ChatMessageTypeEnum.CARD.getValue().equals(message.getType());
        ThrowUtils.throwIf(message == null || !Objects.equals(message.getSenderId(), me)
                        || ChatMessageTypeEnum.SYSTEM.getValue().equals(message.getType()),
                ErrorCode.NOT_FOUND_ERROR, "消息不存在");
        if (flag(message.getRecalled())) {
            return true;
        }
        int seconds = chatProperties.getRecallSeconds();
        long age = System.currentTimeMillis() - message.getCreateTime().getTime();
        ThrowUtils.throwIf(age > Duration.ofSeconds(seconds).toMillis(), ErrorCode.FORBIDDEN_ERROR,
                "超过 " + Math.max(1, seconds / 60) + " 分钟，不能撤回");
        messageMapper.update(null, new UpdateWrapper<ChatMessage>()
                .eq("id", messageId).eq("recalled", 0)
                .set("recalled", 1)
                .set("content", ""));
        reactionMapper.delete(new QueryWrapper<ChatReaction>().eq("messageId", messageId));
        detachImage(message);
        ChatMember mine = memberOf(message.getConversationId(), me);
        if (card && mine != null) {
            revokeIfLastCard(message, mine.getPeerId());
        }
        List<Long> targets = mine == null ? List.of(me) : List.of(me, mine.getPeerId());
        realtimeHub.publish(targets, RealtimeEvents.RECALL,
                Map.of("conversationId", message.getConversationId(), "messageId", messageId, "removed", false));
        return true;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean removeMessage(long messageId) {
        ChatMessage message = messageMapper.selectById(messageId);
        if (message == null || flag(message.getRemoved())) {
            return false;
        }
        messageMapper.update(null, new UpdateWrapper<ChatMessage>()
                .eq("id", messageId)
                .set("recalled", 1)
                .set("removed", 1)
                .set("content", "")
                .set("cardData", null));
        reactionMapper.delete(new QueryWrapper<ChatReaction>().eq("messageId", messageId));
        detachImage(message);
        ChatMember sender = memberOf(message.getConversationId(), message.getSenderId());
        if (ChatMessageTypeEnum.CARD.getValue().equals(message.getType()) && sender != null) {
            revokeIfLastCard(message, sender.getPeerId());
        }
        ChatConversation conversation = conversationMapper.selectById(message.getConversationId());
        List<Long> targets = conversation == null ? List.of(message.getSenderId())
                : List.of(conversation.getUserLow(), conversation.getUserHigh());
        realtimeHub.publish(targets, RealtimeEvents.RECALL,
                Map.of("conversationId", message.getConversationId(), "messageId", messageId, "removed", true));
        return true;
    }

    /**
     * 图片消息撤回、删掉后不再用那张图
     */
    private void detachImage(ChatMessage message) {
        if (ChatMessageTypeEnum.IMAGE.getValue().equals(message.getType())) {
            chatImages.detach(message.getId());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<ChatReactionVO> react(long messageId, String emoji, User loginUser) {
        long me = loginUser.getId();
        String value = StringUtils.trimToNull(emoji);
        ThrowUtils.throwIf(value != null && !ChatEmoji.isEmoji(value), ErrorCode.PARAMS_ERROR, "只能用表情回应");
        ChatMessage message = messageMapper.selectById(messageId);
        ThrowUtils.throwIf(message == null, ErrorCode.NOT_FOUND_ERROR, "消息不存在");
        ChatMember mine = requireMember(message.getConversationId(), me);
        ThrowUtils.throwIf(message.getId() <= nz(mine.getClearedId()), ErrorCode.NOT_FOUND_ERROR, "消息不存在");
        ThrowUtils.throwIf(flag(message.getRecalled())
                        || ChatMessageTypeEnum.SYSTEM.getValue().equals(message.getType()),
                ErrorCode.FORBIDDEN_ERROR, "这条消息不能回应");
        long peerId = mine.getPeerId();
        // 取消自己的回应什么时候都可以
        if (value != null) {
            String muted = ChatRestrictions.mutedRefusal(loginUser);
            ThrowUtils.throwIf(muted != null, ErrorCode.FORBIDDEN_ERROR, muted);
            User peer = userService.getById(peerId);
            ChatRules.State state = stateOf(mine, peer, memberOf(message.getConversationId(), peerId));
            String refusal = ChatRules.reactionRefusal(state, peer != null && relationService.hasBlocked(peerId, me));
            ThrowUtils.throwIf(refusal != null, ErrorCode.FORBIDDEN_ERROR, refusal);
            ThrowUtils.throwIf(state != ChatRules.State.FRIEND && chatRestrictions.isPaused(me),
                    ErrorCode.FORBIDDEN_ERROR, ChatRestrictions.PAUSED);
            if (!rateLimiter.tryAcquire(ChatRateLimiter.REACTION, me, chatProperties.getReactionsPerMinute())) {
                throw new BusinessException(ErrorCode.CHAT_RATE_LIMITED);
            }
        }
        if (!saveReaction(message, me, value)) {
            return reactionsOf(List.of(messageId)).getOrDefault(messageId, new ArrayList<>());
        }
        List<ChatReactionVO> reactions = reactionsOf(List.of(messageId)).getOrDefault(messageId, new ArrayList<>());
        Map<String, Object> event = new HashMap<>();
        event.put("conversationId", message.getConversationId());
        event.put("messageId", messageId);
        event.put("reactions", reactions);
        realtimeHub.publish(List.of(me, peerId), RealtimeEvents.REACTION, event);
        return reactions;
    }

    /**
     * 存我的回应：为空是删掉；每人一条，换表情就改那条。没变时返回 false
     */
    private boolean saveReaction(ChatMessage message, long me, String emoji) {
        QueryWrapper<ChatReaction> mineQuery = new QueryWrapper<ChatReaction>()
                .eq("messageId", message.getId()).eq("userId", me);
        if (emoji == null) {
            return reactionMapper.delete(mineQuery) > 0;
        }
        ChatReaction existing = reactionMapper.selectOne(mineQuery);
        if (existing != null) {
            if (emoji.equals(existing.getEmoji())) {
                return false;
            }
            reactionMapper.update(null, new UpdateWrapper<ChatReaction>().eq("id", existing.getId())
                    .set("emoji", emoji).set("createTime", new Date()));
            return true;
        }
        ChatReaction reaction = new ChatReaction();
        reaction.setConversationId(message.getConversationId());
        reaction.setMessageId(message.getId());
        reaction.setUserId(me);
        reaction.setEmoji(emoji);
        reaction.setCreateTime(new Date());
        try {
            reactionMapper.insert(reaction);
        } catch (DuplicateKeyException e) {
            // 两个标签页同时回应：改成这次的
            reactionMapper.update(null, new UpdateWrapper<ChatReaction>()
                    .eq("messageId", message.getId()).eq("userId", me)
                    .set("emoji", emoji).set("createTime", new Date()));
        }
        return true;
    }

    /**
     * 这些消息的回应，按消息分组，先回应的在前（一次查完）
     */
    private Map<Long, List<ChatReactionVO>> reactionsOf(Collection<Long> messageIds) {
        Map<Long, List<ChatReactionVO>> result = new HashMap<>();
        if (messageIds.isEmpty()) {
            return result;
        }
        reactionMapper.selectList(new QueryWrapper<ChatReaction>()
                        .in("messageId", messageIds).orderByAsc("createTime").orderByAsc("id"))
                .forEach(row -> result.computeIfAbsent(row.getMessageId(), id -> new ArrayList<>())
                        .add(new ChatReactionVO(row.getUserId(), row.getEmoji())));
        return result;
    }

    /**
     * 撤回的是笔记、题单卡片，而且这个会话里我没有别的同一张卡片了：收回对方的只读权限
     */
    private void revokeIfLastCard(ChatMessage message, long peerId) {
        ChatCardTypeEnum type = ChatCardTypeEnum.of(message.getCardType());
        if (type == null || !type.isGrantsAccess() || message.getCardId() == null) {
            return;
        }
        boolean another = messageMapper.exists(new QueryWrapper<ChatMessage>()
                .eq("conversationId", message.getConversationId())
                .eq("senderId", message.getSenderId())
                .eq("type", ChatMessageTypeEnum.CARD.getValue())
                .eq("cardType", message.getCardType())
                .eq("cardId", message.getCardId())
                .eq("recalled", 0)
                .ne("id", message.getId()));
        if (!another) {
            contentShareService.revoke(type.getValue(), message.getCardId(), message.getSenderId(), peerId);
        }
    }

    @Override
    public boolean markRead(long conversationId, long messageId, User loginUser) {
        ChatMember mine = requireMember(conversationId, loginUser.getId());
        if (messageId <= nz(mine.getLastReadId())) {
            return true;
        }
        int updated = memberMapper.update(null, new UpdateWrapper<ChatMember>()
                .eq("id", mine.getId()).lt("lastReadId", messageId)
                .set("lastReadId", messageId));
        if (updated > 0) {
            // 我开着的其他标签页把这个会话的未读清掉
            realtimeHub.publish(List.of(loginUser.getId()), RealtimeEvents.READ,
                    Map.of("conversationId", conversationId, "lastReadId", messageId));
        }
        return true;
    }

    @Override
    public ChatUnreadVO getUnread(User loginUser) {
        long me = loginUser.getId();
        int messages = 0;
        int strangers = 0;
        boolean quiet = false;
        // 侧栏每条消息都可能来问一次：不拼整个会话列表，只看有未读的会话
        List<ChatMember> mine = memberMapper.selectList(new QueryWrapper<ChatMember>()
                .select("id", "conversationId", "peerId", "lastReadId", "clearedId", "muted", "hasSent")
                .eq("userId", me).eq("hidden", 0));
        if (!mine.isEmpty()) {
            Map<Long, ChatConversation> conversations = byId(conversationMapper.selectList(
                    new QueryWrapper<ChatConversation>().select("id", "lastMessageId")
                            .in("id", mine.stream().map(ChatMember::getConversationId).distinct().toList())),
                    ChatConversation::getId);
            Map<Long, Long> unread = unreadCounts(me, mine, conversations);
            List<ChatMember> withUnread = mine.stream()
                    .filter(member -> unread.getOrDefault(member.getConversationId(), 0L) > 0)
                    .toList();
            Set<Long> requests = strangerRequests(me, withUnread);
            for (ChatMember member : withUnread) {
                if (requests.contains(member.getConversationId())) {
                    strangers++;
                    quiet = true;
                } else if (flag(member.getMuted())) {
                    quiet = true;
                } else {
                    messages += unread.get(member.getConversationId()).intValue();
                }
            }
        }
        ChatUnreadVO vo = new ChatUnreadVO();
        vo.setMessages(messages);
        vo.setQuiet(quiet);
        vo.setStrangers(strangers);
        vo.setFriendRequests((int) relationService.countPendingTo(me));
        vo.setNotifications(notificationService.countUnread(me));
        vo.setMutedUntil(ChatRestrictions.mutedUntil(loginUser));
        vo.setPaused(chatRestrictions.isPaused(me));
        return vo;
    }

    // endregion

    // region 给好友功能用的

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void addSystemMessage(long fromUserId, long toUserId, String text) {
        ChatConversation conversation = ensureConversation(fromUserId, toUserId);
        ChatMember from = ensureMember(conversation.getId(), fromUserId, toUserId, false);
        ChatMember to = ensureMember(conversation.getId(), toUserId, fromUserId, false);
        ChatMessage message = newMessage(conversation.getId(), fromUserId, ChatMessageTypeEnum.SYSTEM, text);
        messageMapper.insert(message);
        touchConversation(conversation.getId(), message);
        memberMapper.update(null, new UpdateWrapper<ChatMember>().eq("id", from.getId())
                .set("hidden", 0)
                .set("lastReadId", message.getId()));
        memberMapper.update(null, new UpdateWrapper<ChatMember>().eq("id", to.getId()).set("hidden", 0));
        realtimeHub.publish(List.of(fromUserId, toUserId), RealtimeEvents.MESSAGE, toMessageVO(message));
    }

    @Override
    public void resetGreetings(long userId, long otherId) {
        ChatConversation conversation = findConversation(userId, otherId);
        if (conversation != null) {
            memberMapper.update(null, new UpdateWrapper<ChatMember>()
                    .eq("conversationId", conversation.getId())
                    .set("hasSent", 0));
        }
    }

    @Override
    public void removeUser(long userId) {
        memberMapper.delete(new QueryWrapper<ChatMember>().eq("userId", userId));
    }

    // endregion

    /**
     * 按看的人算每个会话的状态、未读、最后一条消息；查询次数固定，不随会话个数增加
     */
    List<ConversationVO> buildConversations(long me, List<ChatMember> mine) {
        if (mine.isEmpty()) {
            return new ArrayList<>();
        }
        List<Long> conversationIds = mine.stream().map(ChatMember::getConversationId).distinct().toList();
        Set<Long> peerIds = new HashSet<>(mine.stream().map(ChatMember::getPeerId).toList());
        Map<Long, ChatConversation> conversations = byId(conversationMapper.selectByIds(conversationIds),
                ChatConversation::getId);
        Map<Long, ChatMember> peerMembers = new HashMap<>();
        memberMapper.selectList(new QueryWrapper<ChatMember>()
                        .in("conversationId", conversationIds).ne("userId", me))
                .forEach(member -> peerMembers.putIfAbsent(member.getConversationId(), member));
        Map<Long, User> users = byId(userService.listByIds(peerIds), User::getId);
        Map<Long, Friendship> friendships = relationService.friendships(me, peerIds);
        Set<Long> blocked = relationService.blockedAmong(me, peerIds);
        Map<Long, Long> incoming = relationService.pendingRequestsFrom(peerIds, me);
        Set<Long> outgoing = relationService.pendingRequestsTo(me, peerIds);
        List<Long> lastIds = conversations.values().stream()
                .map(ChatConversation::getLastMessageId).filter(Objects::nonNull).toList();
        Map<Long, ChatMessage> lastMessages = lastIds.isEmpty() ? new HashMap<>()
                : byId(messageMapper.selectByIds(lastIds), ChatMessage::getId);
        Map<Long, Long> unread = unreadCounts(me, mine, conversations);

        List<ConversationVO> result = new ArrayList<>();
        for (ChatMember member : mine) {
            ChatConversation conversation = conversations.get(member.getConversationId());
            if (conversation == null) {
                continue;
            }
            long peerId = member.getPeerId();
            User peer = users.get(peerId);
            ChatMember peerMember = peerMembers.get(conversation.getId());
            Friendship friendship = friendships.get(peerId);
            ChatRules.State state = ChatRules.state(peer == null, blocked.contains(peerId), friendship != null,
                    flag(member.getHasSent()), peerMember != null && flag(peerMember.getHasSent()));
            ConversationVO vo = new ConversationVO();
            vo.setId(conversation.getId());
            vo.setPeer(peer == null ? null : toUserVO(peer));
            vo.setRemark(friendship == null ? null : friendship.getRemark());
            vo.setState(state.getValue());
            vo.setPinned(flag(member.getPinned()));
            vo.setMuted(flag(member.getMuted()));
            vo.setDone(isDone(member, conversation));
            vo.setUnread(unread.getOrDefault(conversation.getId(), 0L).intValue());
            vo.setLastReadId(nz(member.getLastReadId()));
            ChatMessage last = conversation.getLastMessageId() == null ? null
                    : lastMessages.get(conversation.getLastMessageId());
            // 删除会话之前的最后一条不再显示
            if (last != null && last.getId() > nz(member.getClearedId())) {
                vo.setLastMessage(toMessageVO(last));
            }
            vo.setLastMessageTime(conversation.getLastMessageTime() != null
                    ? conversation.getLastMessageTime() : conversation.getCreateTime());
            vo.setRequestId(incoming.get(peerId));
            vo.setRequestSent(outgoing.contains(peerId));
            result.add(vo);
        }
        return result;
    }

    /**
     * 有未读的会话和条数。先用会话的最后一条挑出可能有未读的（最后一条在我读到、删除到的位置之后），
     * 一般没几个，再按每个会话自己的范围数（selectUnreadCounts）；一个都没有就不查
     */
    private Map<Long, Long> unreadCounts(long me, List<ChatMember> mine, Map<Long, ChatConversation> conversations) {
        List<UnreadRange> ranges = new ArrayList<>();
        for (ChatMember member : mine) {
            ChatConversation conversation = conversations.get(member.getConversationId());
            Long lastId = conversation == null ? null : conversation.getLastMessageId();
            long after = Math.max(nz(member.getLastReadId()), nz(member.getClearedId()));
            if (lastId != null && lastId > after) {
                ranges.add(new UnreadRange(member.getConversationId(), after));
            }
        }
        Map<Long, Long> unread = new HashMap<>();
        if (ranges.isEmpty()) {
            return unread;
        }
        for (ConversationUnreadRow row : messageMapper.selectUnreadCounts(me, ranges)) {
            unread.put(row.getConversationId(), row.getUnread() == null ? 0 : row.getUnread());
        }
        return unread;
    }

    /**
     * 这些会话里哪些是陌生人发来、我还没回的（状态 request，侧栏放进「陌生人消息」）。
     * 只有我没发过的才可能是，所以一般不用查；规则同 ChatRules.state
     */
    private Set<Long> strangerRequests(long me, List<ChatMember> members) {
        List<ChatMember> silent = members.stream().filter(member -> !flag(member.getHasSent())).toList();
        Set<Long> requests = new HashSet<>();
        if (silent.isEmpty()) {
            return requests;
        }
        Set<Long> peerIds = new HashSet<>(silent.stream().map(ChatMember::getPeerId).toList());
        Set<Long> present = userService.listByIds(peerIds).stream().map(User::getId).collect(Collectors.toSet());
        Map<Long, Friendship> friendships = relationService.friendships(me, peerIds);
        Set<Long> blocked = relationService.blockedAmong(me, peerIds);
        Set<Long> peerSent = memberMapper.selectList(new QueryWrapper<ChatMember>()
                        .select("conversationId", "hasSent")
                        .in("conversationId", silent.stream().map(ChatMember::getConversationId).toList())
                        .ne("userId", me))
                .stream()
                .filter(member -> flag(member.getHasSent()))
                .map(ChatMember::getConversationId)
                .collect(Collectors.toSet());
        for (ChatMember member : silent) {
            long peerId = member.getPeerId();
            ChatRules.State state = ChatRules.state(!present.contains(peerId), blocked.contains(peerId),
                    friendships.containsKey(peerId), false, peerSent.contains(member.getConversationId()));
            if (state == ChatRules.State.REQUEST) {
                requests.add(member.getConversationId());
            }
        }
        return requests;
    }

    static ChatUserVO toUserVO(User user) {
        ChatUserVO vo = new ChatUserVO();
        vo.setId(user.getId());
        vo.setUserName(user.getUserName());
        vo.setUserAvatar(user.getUserAvatar());
        vo.setUserProfile(user.getUserProfile());
        vo.setUserRole(user.getUserRole());
        return vo;
    }

    static ChatMessageVO toMessageVO(ChatMessage message) {
        ChatMessageVO vo = new ChatMessageVO();
        vo.setId(message.getId());
        vo.setConversationId(message.getConversationId());
        vo.setSenderId(message.getSenderId());
        vo.setType(message.getType());
        boolean recalled = flag(message.getRecalled());
        vo.setRecalled(recalled);
        vo.setRemoved(flag(message.getRemoved()));
        vo.setContent(recalled ? null : message.getContent());
        vo.setReactions(new ArrayList<>());
        if (ChatMessageTypeEnum.IMAGE.getValue().equals(message.getType())) {
            // 图片在 image 里，content 不给（是存地址的 JSON）；过期了没有由 withCards 按看的时候算
            vo.setContent(null);
            vo.setImage(recalled ? null : ChatImages.parse(message.getContent()));
        }
        if (!recalled && ChatMessageTypeEnum.CARD.getValue().equals(message.getType())) {
            // 只用快照；要按看的人算时用 withCards
            vo.setCardType(message.getCardType());
            vo.setCardId(message.getCardId());
            vo.setCard(ChatCards.fromMessage(message));
        }
        vo.setClientId(message.getClientId());
        vo.setCreateTime(message.getCreateTime());
        return vo;
    }

    /**
     * 消息转 VO，卡片按看的人算（没有卡片时不查库），带上回应（一次查完）；过期的图片不给地址
     */
    private List<ChatMessageVO> withCards(List<ChatMessage> rows, User viewer) {
        Map<Long, ChatCardVO> cards = chatCardService.resolve(rows, viewer);
        Map<Long, List<ChatReactionVO>> reactions = reactionsOf(rows.stream()
                .filter(row -> !flag(row.getRecalled()))
                .map(ChatMessage::getId)
                .toList());
        return rows.stream().map(row -> {
            ChatMessageVO vo = toMessageVO(row);
            ChatCardVO card = cards.get(row.getId());
            if (card != null) {
                vo.setCard(card);
            }
            List<ChatReactionVO> list = reactions.get(row.getId());
            if (list != null) {
                vo.setReactions(list);
            }
            ChatImageVO image = vo.getImage();
            if (image != null && chatImages.isExpired(row.getCreateTime())) {
                image.setUrl(null);
                image.setExpired(true);
            }
            return vo;
        }).toList();
    }

    private ChatMessageVO withCard(ChatMessage message, User viewer) {
        return withCards(List.of(message), viewer).getFirst();
    }

    private List<ChatMember> visibleMembers(long userId) {
        return memberMapper.selectList(new QueryWrapper<ChatMember>().eq("userId", userId).eq("hidden", 0));
    }

    private ChatMember requireMember(long conversationId, long userId) {
        ChatMember member = memberOf(conversationId, userId);
        ThrowUtils.throwIf(member == null, ErrorCode.NOT_FOUND_ERROR, "会话不存在");
        return member;
    }

    private ChatMember memberOf(long conversationId, long userId) {
        return memberMapper.selectOne(new QueryWrapper<ChatMember>()
                .eq("conversationId", conversationId).eq("userId", userId));
    }

    private ChatConversation findConversation(long userId, long otherId) {
        return conversationMapper.selectOne(new QueryWrapper<ChatConversation>()
                .eq("userLow", Math.min(userId, otherId)).eq("userHigh", Math.max(userId, otherId)));
    }

    /**
     * 一对人只有一个会话（唯一索引）；两边同时建时后来的那个读已有的
     */
    private ChatConversation ensureConversation(long userId, long otherId) {
        ChatConversation existing = findConversation(userId, otherId);
        if (existing != null) {
            return existing;
        }
        ChatConversation conversation = new ChatConversation();
        conversation.setUserLow(Math.min(userId, otherId));
        conversation.setUserHigh(Math.max(userId, otherId));
        conversation.setCreateTime(new Date());
        try {
            conversationMapper.insert(conversation);
            return conversation;
        } catch (DuplicateKeyException e) {
            ChatConversation again = findConversation(userId, otherId);
            if (again == null) {
                throw e;
            }
            return again;
        }
    }

    private ChatMember ensureMember(long conversationId, long userId, long peerId, boolean hidden) {
        ChatMember existing = memberOf(conversationId, userId);
        if (existing != null) {
            return existing;
        }
        ChatMember member = new ChatMember();
        member.setConversationId(conversationId);
        member.setUserId(userId);
        member.setPeerId(peerId);
        member.setLastReadId(0L);
        member.setClearedId(0L);
        member.setHidden(hidden ? 1 : 0);
        member.setPinned(0);
        member.setMuted(0);
        member.setHasSent(0);
        member.setCreateTime(new Date());
        try {
            memberMapper.insert(member);
            return member;
        } catch (DuplicateKeyException e) {
            ChatMember again = memberOf(conversationId, userId);
            if (again == null) {
                throw e;
            }
            return again;
        }
    }

    private static ChatMessage newMessage(long conversationId, long senderId, ChatMessageTypeEnum type,
                                          String content) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversationId);
        message.setSenderId(senderId);
        message.setType(type.getValue());
        message.setContent(content);
        message.setRecalled(0);
        message.setCreateTime(new Date());
        return message;
    }

    /**
     * 会话的最后一条消息往后挪（并发时只往后不往前）
     */
    private void touchConversation(long conversationId, ChatMessage message) {
        conversationMapper.update(null, new UpdateWrapper<ChatConversation>()
                .eq("id", conversationId)
                .and(w -> w.isNull("lastMessageId").or().lt("lastMessageId", message.getId()))
                .set("lastMessageId", message.getId())
                .set("lastMessageTime", message.getCreateTime()));
    }

    private ChatMessage findByClientId(long senderId, String clientId) {
        if (clientId == null) {
            return null;
        }
        return messageMapper.selectOne(new QueryWrapper<ChatMessage>()
                .eq("senderId", senderId).eq("clientId", clientId));
    }

    /**
     * 最近 24 小时里我先给几个陌生人打过招呼
     */
    private long countRecentGreetings(long userId) {
        Date since = new Date(System.currentTimeMillis() - Duration.ofDays(1).toMillis());
        return memberMapper.selectCount(new QueryWrapper<ChatMember>().eq("userId", userId).ge("greetTime", since));
    }

    private void publishConversationChanged(long userId, long conversationId) {
        realtimeHub.publish(List.of(userId), RealtimeEvents.CONVERSATION, Map.of("conversationId", conversationId));
    }

    private static <T> Map<Long, T> byId(Collection<T> rows, Function<T, Long> id) {
        Map<Long, T> map = new HashMap<>();
        for (T row : rows) {
            map.put(id.apply(row), row);
        }
        return map;
    }

    /**
     * 标为完成以后没有新消息
     */
    static boolean isDone(ChatMember member, ChatConversation conversation) {
        long doneId = nz(member.getDoneId());
        return doneId > 0 && nz(conversation.getLastMessageId()) <= doneId;
    }

    private static boolean flag(Integer value) {
        return value != null && value != 0;
    }

    private static long nz(Long value) {
        return value == null ? 0 : value;
    }
}
