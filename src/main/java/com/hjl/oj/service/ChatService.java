package com.hjl.oj.service;

import com.hjl.oj.model.dto.chat.ChatConversationUpdateRequest;
import com.hjl.oj.model.dto.chat.ChatSendRequest;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.enums.ChatCardTypeEnum;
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

    /**
     * 撤回：文字和卡片都能撤；撤回笔记、题单卡片时，这个会话里没有别的同一张卡片就一起收回对方的只读权限
     */
    boolean recallMessage(long messageId, User loginUser);

    /**
     * 给某个人发一张卡片（分享），没有会话就建一个。好友都能发；不是好友时只能发题目、题解、提交、战绩，
     * 而且要已经聊起来（或者对方先发来、我这是回复）；笔记、题单只能发给好友。
     * grant 为 true 时同时给对方开只读（笔记、自己的题单）
     *
     * @param cardData 分享时的快照（ChatCards.toData）
     * @param caption  附言，可以为空
     */
    ChatMessageVO sendCard(long peerId, ChatCardTypeEnum type, Long cardId, String cardData, String caption,
                           boolean grant, User loginUser);

    /**
     * 「分享过的」：会话里没撤回的卡片，新的在前；type 为空是全部，beforeId 往前翻
     */
    List<ChatMessageVO> listShared(long conversationId, String type, Long beforeId, Integer limit, User loginUser);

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
