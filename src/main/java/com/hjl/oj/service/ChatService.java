package com.hjl.oj.service;

import com.hjl.oj.model.dto.chat.ChatConversationUpdateRequest;
import com.hjl.oj.model.dto.chat.ChatSendRequest;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.ChatMessageVO;
import com.hjl.oj.model.vo.ChatUnreadVO;
import com.hjl.oj.model.vo.ConversationVO;

import java.util.List;

/**
 * 一对一聊天。规则见 AGENTS.md「好友和聊天」
 */
public interface ChatService {

    /**
     * 我的会话：置顶的在前，其余按最后一条消息的时间
     */
    List<ConversationVO> listConversations(User loginUser);

    ConversationVO getConversation(long conversationId, User loginUser);

    /**
     * 打开和某个人的会话，没有就建一个；对方在我发消息前看不到它
     */
    ConversationVO openConversation(long peerId, User loginUser);

    boolean updateConversation(ChatConversationUpdateRequest request, User loginUser);

    /**
     * 删除会话：只删我这边（从列表里去掉，之前的消息不再显示），对方不受影响
     */
    boolean deleteConversation(long conversationId, User loginUser);

    /**
     * 按 id 翻消息：afterId 有值时取它之后的（补拉），否则取 beforeId 之前的（往上翻）；都按时间正序返回
     */
    List<ChatMessageVO> listMessages(long conversationId, Long beforeId, Long afterId, Integer limit, User loginUser);

    ChatMessageVO sendMessage(ChatSendRequest request, User loginUser);

    boolean recallMessage(long messageId, User loginUser);

    boolean markRead(long conversationId, long messageId, User loginUser);

    ChatUnreadVO getUnread(User loginUser);

    /**
     * 在两个人的会话里加一条系统提示（例如「你们已经是好友了」），两边的会话都会出现在列表里
     */
    void addSystemMessage(long fromUserId, long toUserId, String text);

    /**
     * 删好友、拉黑后，两个人回到「各能先发一条」的状态
     */
    void resetGreetings(long userId, long otherId);

    /**
     * 删用户：去掉他这边的会话（对方的会话和消息留着，显示「已注销」）
     */
    void removeUser(long userId);
}
