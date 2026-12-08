package com.hjl.oj.service;

import com.hjl.oj.model.entity.User;
import com.hjl.oj.model.vo.FriendPresenceVO;

import java.util.List;

/**
 * 在线状态：开着网站（有推送连接）就算在线，好友之间互相看得到。规则见 AGENTS.md「在线状态」
 */
public interface PresenceService {

    /**
     * 我的好友里看得到的那些人的状态；我关了在线状态时一个都看不到。
     * 不在线、30 天内也没来过的不列出来
     */
    List<FriendPresenceVO> listFriends(User loginUser);

    /**
     * 这个人改了「显示在线状态」：告诉开着网站的好友（看得到了 / 看不到了），他自己的其他标签页重新拉
     */
    void settingChanged(long userId);

    boolean isOnline(long userId);
}
