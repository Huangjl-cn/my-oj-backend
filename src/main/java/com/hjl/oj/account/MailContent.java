package com.hjl.oj.account;

import java.util.Map;

/**
 * 一封邮件的内容：标题、纯文字版、HTML 版（可以为空），以及 HTML 里用 {@code cid:名字} 引用的图片
 * （名字 → classpath 路径，随信作为附件发出）。邮箱能显示 HTML 就显示 HTML，否则显示纯文字版
 */
public record MailContent(String subject, String text, String html, Map<String, String> inlineImages) {

    public MailContent {
        inlineImages = inlineImages == null ? Map.of() : Map.copyOf(inlineImages);
    }
}
