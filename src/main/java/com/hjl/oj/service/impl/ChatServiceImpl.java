package com.hjl.oj.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.hjl.oj.chat.ChatProperties;
import com.hjl.oj.chat.ChatRateLimiter;
import com.hjl.oj.chat.ChatRules;
import com.hjl.oj.chat.SensitiveWordFilter;
import com.hjl.oj.common.ErrorCode;
import com.hjl.oj.exception.BusinessException;
import com.hjl.oj.exception.ThrowUtils;
import com.hjl.oj.mapper.ChatConversationMapper;
import com.hjl.oj.mapper.ChatMemberMapper;
import com.hjl.oj.mapper.ChatMessageMapper;
import com.hjl.oj.model.dto.chat.ChatConversationUpdateRequest;
import com.hjl.oj.model.dto.chat.ChatSendRequest;
import com.hjl.oj.model.dto.chat.ConversationUnreadRow;
import com.hjl.oj.model.entity.ChatConversation;
import com.hjl.oj.model.entity.ChatMember;
import com.hjl.oj.model.entity.ChatMessage;
import com.hjl.oj.model.entity.Friendship;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ChatMessageTypeEnum;
import com.hjl.oj.model.enums.MessagePermissionEnum;
import com.hjl.oj.model.vo.ChatMessageVO;
import com.hjl.oj.model.vo.ChatUnreadVO;
import com.hjl.oj.model.vo.ChatUserVO;
import com.hjl.oj.model.vo.ConversationVO;
import com.hjl.oj.realtime.RealtimeEvents;
import com.hjl.oj.realtime.RealtimeHub;
import com.hjl.oj.service.ChatService;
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
        if (flag(mine.getHidden())) {
            memberMapper.update(null, new UpdateWrapper<ChatMember>().eq("id", mine.getId()).set("hidden", 0));
            mine.setHidden(0);
        }
        // 对方那边先建好、先藏着：我发了消息才出现在他的列表里
        ensureMember(conversation.getId(), peerId, me, true);
        return buildConversations(me, List.of(mine)).get(0);
    }

    @Override
    public boolean updateConversation(ChatConversationUpdateRequest request, User loginUser) {
        ThrowUtils.throwIf(request == null || request.getConversationId() == null, ErrorCode.PARAMS_ERROR);
        ChatMember mine = requireMember(request.getConversationId(), loginUser.getId());
        if (request.getPinned() == null && request.getMuted() == null) {
            return true;
        }
        UpdateWrapper<ChatMember> update = new UpdateWrapper<ChatMember>().eq("id", mine.getId());
        if (request.getPinned() != null) {
            update.set("pinned", request.getPinned() ? 1 : 0);
        }
        if (request.getMuted() != null) {
            update.set("muted", request.getMuted() ? 1 : 0);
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
            return messageMapper.selectList(query).stream().map(ChatServiceImpl::toMessageVO).toList();
        }
        query.gt("id", floor);
        if (beforeId != null) {
            query.lt("id", beforeId);
        }
        query.orderByDesc("id").last("LIMIT " + size);
        List<ChatMessage> rows = new ArrayList<>(messageMapper.selectList(query));
        Collections.reverse(rows);
        return rows.stream().map(ChatServiceImpl::toMessageVO).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ChatMessageVO sendMessage(ChatSendRequest request, User loginUser) {
        ThrowUtils.throwIf(request == null || request.getConversationId() == null, ErrorCode.PARAMS_ERROR);
        String content = request.getContent();
        ThrowUtils.throwIf(content == null || content.isBlank(), ErrorCode.PARAMS_ERROR, "消息不能为空");
        int maxLength = chatProperties.getMaxMessageLength();
        ThrowUtils.throwIf(content.length() > maxLength, ErrorCode.PARAMS_ERROR, "一条消息最多 " + maxLength + " 字");
        String clientId = StringUtils.trimToNull(request.getClientId());
        ThrowUtils.throwIf(clientId != null && clientId.length() > MAX_CLIENT_ID_LENGTH, ErrorCode.PARAMS_ERROR);

        long me = loginUser.getId();
        // 页面重试同一条：已经存过就直接返回，不再算规则和频率
        ChatMessage saved = findByClientId(me, clientId);
        if (saved != null) {
            return toMessageVO(saved);
        }

        long conversationId = request.getConversationId();
        ChatMember mine = requireMember(conversationId, me);
        long peerId = mine.getPeerId();
        User peer = userService.getById(peerId);
        ChatMember peerMember = memberOf(conversationId, peerId);
        ChatRules.State state = ChatRules.state(peer == null, relationService.hasBlocked(me, peerId),
                peer != null && relationService.isFriend(me, peerId), flag(mine.getHasSent()),
                peerMember != null && flag(peerMember.getHasSent()));
        long greetings = state == ChatRules.State.NEW ? countRecentGreetings(me) : 0;
        ChatRules.SendCheck check = ChatRules.checkSend(state,
                peer != null && relationService.hasBlocked(peerId, me),
                peer == null ? MessagePermissionEnum.ALL : MessagePermissionEnum.of(peer.getMessagePermission()),
                greetings, chatProperties.getGreetingsPerDay());
        if (!check.allowed()) {
            throw new BusinessException(ErrorCode.FORBIDDEN_ERROR, check.refusal());
        }
        if (!rateLimiter.tryAcquire(me, chatProperties.getMessagesPerMinute())) {
            throw new BusinessException(ErrorCode.CHAT_RATE_LIMITED);
        }

        ChatMessage message = newMessage(conversationId, me, ChatMessageTypeEnum.TEXT,
                sensitiveWordFilter.mask(content));
        message.setClientId(clientId);
        try {
            messageMapper.insert(message);
        } catch (DuplicateKeyException e) {
            ChatMessage existing = findByClientId(me, clientId);
            if (existing != null) {
                return toMessageVO(existing);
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

        ChatMessageVO vo = toMessageVO(message);
        realtimeHub.publish(List.of(me, peerId), RealtimeEvents.MESSAGE, vo);
        return vo;
    }

    @Override
    public boolean recallMessage(long messageId, User loginUser) {
        long me = loginUser.getId();
        ChatMessage message = messageMapper.selectById(messageId);
        ThrowUtils.throwIf(message == null || !Objects.equals(message.getSenderId(), me)
                        || !ChatMessageTypeEnum.TEXT.getValue().equals(message.getType()),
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
        ChatMember mine = memberOf(message.getConversationId(), me);
        List<Long> targets = mine == null ? List.of(me) : List.of(me, mine.getPeerId());
        realtimeHub.publish(targets, RealtimeEvents.RECALL,
                Map.of("conversationId", message.getConversationId(), "messageId", messageId));
        return true;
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
        for (ConversationVO conversation : buildConversations(me, visibleMembers(me))) {
            int unread = conversation.getUnread() == null ? 0 : conversation.getUnread();
            if (unread == 0) {
                continue;
            }
            if (ChatRules.State.REQUEST.getValue().equals(conversation.getState())) {
                strangers++;
                quiet = true;
            } else if (Boolean.TRUE.equals(conversation.getMuted())) {
                quiet = true;
            } else {
                messages += unread;
            }
        }
        ChatUnreadVO vo = new ChatUnreadVO();
        vo.setMessages(messages);
        vo.setQuiet(quiet);
        vo.setStrangers(strangers);
        vo.setFriendRequests((int) relationService.countPendingTo(me));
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
        Map<Long, Long> unread = new HashMap<>();
        for (ConversationUnreadRow row : messageMapper.selectUnreadCounts(me, conversationIds)) {
            unread.put(row.getConversationId(), row.getUnread() == null ? 0 : row.getUnread());
        }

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
        vo.setContent(recalled ? null : message.getContent());
        vo.setClientId(message.getClientId());
        vo.setCreateTime(message.getCreateTime());
        return vo;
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

    private static boolean flag(Integer value) {
        return value != null && value != 0;
    }

    private static long nz(Long value) {
        return value == null ? 0 : value;
    }
}
