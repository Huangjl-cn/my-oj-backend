package com.hjl.oj.chat;

import cn.hutool.json.JSONUtil;
import com.hjl.oj.model.entity.ChatMessage;
import com.hjl.oj.model.vo.ChatCardVO;
import org.apache.commons.lang3.StringUtils;

/**
 * 卡片消息的快照：分享时把卡片上要显示的东西（标题、提交结果、战绩的数字……）存进 chat_message.cardData，
 * 对象后来删了、收回了，卡片还能显示「已失效」和原来的标题。快照就是填了一部分字段的 ChatCardVO
 */
public final class ChatCards {

    private ChatCards() {
    }

    /**
     * 快照转成存库的 JSON；类型、对象 id 在别的列里，能不能打开是现算的，都不存
     */
    public static String toData(ChatCardVO snapshot) {
        snapshot.setType(null);
        snapshot.setId(null);
        snapshot.setAvailable(null);
        return JSONUtil.toJsonStr(snapshot);
    }

    /**
     * 只用快照的卡片（会话列表的摘要、推送）；坏掉的快照当作只有类型
     */
    public static ChatCardVO fromMessage(ChatMessage message) {
        ChatCardVO card = null;
        if (StringUtils.isNotBlank(message.getCardData())) {
            try {
                card = JSONUtil.toBean(message.getCardData(), ChatCardVO.class);
            } catch (RuntimeException e) {
                card = null;
            }
        }
        if (card == null) {
            card = new ChatCardVO();
        }
        card.setType(message.getCardType());
        card.setId(message.getCardId());
        card.setAvailable(true);
        return card;
    }
}
