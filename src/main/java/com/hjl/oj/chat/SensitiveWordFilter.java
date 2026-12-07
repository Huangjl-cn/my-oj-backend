package com.hjl.oj.chat;

import cn.hutool.dfa.FoundWord;
import cn.hutool.dfa.WordTree;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * 聊天消息的敏感词：命中的字换成 *（Hutool 的 DFA；词表在 chat/sensitive-words.txt，一行一个，# 开头是注释）。
 * 不分大小写；词中间夹着空格也认得出来（WordTree 默认跳过这些字符）。
 */
@Slf4j
@Component
public class SensitiveWordFilter {

    private static final String WORDS_FILE = "chat/sensitive-words.txt";

    private final WordTree tree = new WordTree();

    private final boolean empty;

    public SensitiveWordFilter() {
        this(readWords());
    }

    SensitiveWordFilter(Collection<String> words) {
        List<String> cleaned = words.stream()
                .map(String::trim)
                .filter(word -> !word.isEmpty() && !word.startsWith("#"))
                .map(word -> word.toLowerCase(Locale.ROOT))
                .toList();
        tree.addWords(cleaned);
        empty = cleaned.isEmpty();
    }

    public String mask(String text) {
        if (empty || text == null || text.isEmpty()) {
            return text;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        // 个别字符转小写后长度会变，位置就对不上了：这时按原文找（只是不再忽略大小写）
        String haystack = lower.length() == text.length() ? lower : text;
        List<FoundWord> found = tree.matchAllWords(haystack, -1, true, true);
        if (found.isEmpty()) {
            return text;
        }
        char[] chars = text.toCharArray();
        for (FoundWord word : found) {
            for (int i = word.getStartIndex(); i <= word.getEndIndex() && i < chars.length; i++) {
                if (!Character.isWhitespace(chars[i])) {
                    chars[i] = '*';
                }
            }
        }
        return new String(chars);
    }

    private static List<String> readWords() {
        ClassPathResource resource = new ClassPathResource(WORDS_FILE);
        if (!resource.exists()) {
            log.warn("没有敏感词表 {}，聊天消息不做过滤", WORDS_FILE);
            return List.of();
        }
        try (InputStream in = resource.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        } catch (IOException e) {
            log.warn("读不了敏感词表 {}，聊天消息不做过滤", WORDS_FILE, e);
            return List.of();
        }
    }
}
