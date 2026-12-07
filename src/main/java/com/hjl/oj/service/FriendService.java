package com.hjl.oj.service;

import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.ChatUserVO;
import com.hjl.oj.model.vo.FriendRequestVO;
import com.hjl.oj.model.vo.FriendVO;
import com.hjl.oj.model.vo.UserCardVO;

import java.util.List;

/**
 * 好友：申请、通过 / 忽略、备注、删除、拉黑，以及用户卡片。规则见 AGENTS.md「好友和聊天」
 */
public interface FriendService {

    /**
     * 申请加好友（不带附言，要说的话在聊天里说）。对方已经申请过我就直接成为好友
     *
     * @return sent 已申请，等对方处理 / friends 已经是好友
     */
    String sendRequest(long targetId, User loginUser);

    List<FriendRequestVO> listRequests(User loginUser);

    boolean handleRequest(long requestId, boolean accept, User loginUser);

    List<FriendVO> listFriends(User loginUser);

    boolean setRemark(long friendId, String remark, User loginUser);

    /**
     * 删好友：两边都解除，聊天记录留着，回到陌生人「各能先发一条」的状态；不通知对方
     */
    boolean deleteFriend(long friendId, User loginUser);

    /**
     * 拉黑：同时删好友，对方加不了我、发不了消息；不通知对方
     */
    boolean block(long targetId, User loginUser);

    boolean unblock(long targetId, User loginUser);

    List<ChatUserVO> listBlocked(User loginUser);

    UserCardVO getCard(long userId, User loginUser);

    /**
     * 按完整账号找人（不做模糊搜索，免得被一个个试出来）；没有就是 null
     */
    UserCardVO findByAccount(String account, User loginUser);

    /**
     * 删用户时清掉他的好友、申请、黑名单和会话
     */
    void removeUser(long userId);
}
