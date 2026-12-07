package com.hjl.oj.service;

import com.hjl.oj.model.dto.share.ShareRevokeRequest;
import com.hjl.oj.model.dto.share.ShareSendRequest;
import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.ShareRecipientVO;
import com.hjl.oj.model.vo.ShareResultVO;

import java.util.List;

/**
 * 分享：在和每个人的会话里各发一张卡片（附言跟在卡片上）；笔记、自己的题单同时给对方开只读。规则见 AGENTS.md「分享」
 */
public interface ShareService {

    /**
     * 一次最多发给几个人
     */
    int MAX_TARGETS = 20;

    /**
     * 附言最多几个字
     */
    int MAX_MESSAGE_LENGTH = 200;

    /**
     * 先检查我能不能分享这个（自己的笔记和题单、审核通过的题、判完的提交），存下快照，再逐个发；
     * 一个人发不了（不是好友、对方不接收……）不影响其他人，结果里逐个说明
     */
    List<ShareResultVO> send(ShareSendRequest request, User loginUser);

    /**
     * 收回：对方不能再看，聊天里的卡片显示「已失效」
     */
    boolean revoke(ShareRevokeRequest request, User loginUser);

    /**
     * 这篇笔记 / 这个题单现在分享给了谁（还是好友的），新的在前
     */
    List<ShareRecipientVO> listRecipients(String type, long id, User loginUser);
}
