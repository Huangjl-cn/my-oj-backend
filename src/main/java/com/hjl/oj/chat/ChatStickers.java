package com.hjl.oj.chat;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * OJ 表情：sticker 消息的 content 是这里的标识。图在前端（services/stickers.ts，两边的标识要一致），
 * 这里只认标识、给会话预览和举报快照用的名字
 */
public final class ChatStickers {

    private static final Map<String, String> NAMES = new LinkedHashMap<>();

    static {
        NAMES.put("ac", "AC");
        NAMES.put("wa", "WA");
        NAMES.put("tle", "TLE");
        NAMES.put("mle", "MLE");
        NAMES.put("re", "RE");
        NAMES.put("ce", "CE");
        NAMES.put("ak", "AK");
        NAMES.put("orz", "orz");
        NAMES.put("mo", "%%%");
        NAMES.put("oneshot", "一遍过");
        NAMES.put("steady", "稳了");
        NAMES.put("tight", "卡常");
        NAMES.put("zero", "爆零");
        NAMES.put("carry", "求带");
        NAMES.put("retry", "再交一发");
        NAMES.put("konjac", "我是蒟蒻");
    }

    private ChatStickers() {
    }

    public static boolean isValid(String key) {
        return key != null && NAMES.containsKey(key);
    }

    /**
     * 表情的名字；不认识的标识原样返回
     */
    public static String nameOf(String key) {
        return NAMES.getOrDefault(key, key);
    }
}
