package com.hjl.oj.companion.memory;

import java.util.List;

/**
 * 用户在一段对话里问过的问题（原文，按时间正序），压缩时附在笔记后面。
 *
 * @param earlier             上一次压缩之前问的（上一次已经附过，这次在字数上限内尽量附上最近的）
 * @param sinceLastCompaction 上一次压缩以来问的，全部原文附上；还没压缩过时是全部
 */
public record UserQuestions(List<String> earlier, List<String> sinceLastCompaction) {

    public UserQuestions {
        earlier = List.copyOf(earlier);
        sinceLastCompaction = List.copyOf(sinceLastCompaction);
    }

    public static UserQuestions none() {
        return new UserQuestions(List.of(), List.of());
    }
}
