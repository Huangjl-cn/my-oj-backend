package com.hjl.oj.account;

import org.springframework.core.io.ClassPathResource;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 验证码邮件：HTML 版套 resources/mail/code.html（{{名字}} 换成内容），鸭鸭 mail/logo.png 嵌在信里；
 * 纯文字版内容相同。三种用途只换标题和第一句
 */
final class CodeMail {

    static final String TEMPLATE = "mail/code.html";

    static final String LOGO = "mail/logo.png";

    private static final String HTML = load(TEMPLATE).replaceAll("(?s)<!--.*?-->\\s*", "");

    private CodeMail() {
    }

    static MailContent of(EmailCodes.Purpose purpose, String code, int minutes, String siteUrl) {
        String title = purpose.title();
        String lead = "你正在" + purpose.action() + "，把验证码填到页面上：";
        String site = siteUrl.replaceAll("/+$", "");
        String host = site.replaceFirst("^[a-zA-Z]+://", "");
        Map<String, String> values = Map.of(
                "title", title,
                "lead", lead,
                "code", code,
                "minutes", String.valueOf(minutes),
                "siteUrl", site,
                "siteHost", host);
        String html = HTML;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            html = html.replace("{{" + entry.getKey() + "}}", HtmlUtils.htmlEscape(entry.getValue()));
        }
        String text = title + "\n\n"
                + lead + "\n\n"
                + code + "\n\n"
                + minutes + " 分钟内有效，不要告诉别人。\n\n"
                + "不是你本人操作就忽略这封邮件，不会有任何变化。\n"
                + "这是系统发的邮件，回复没人看。\n\n"
                + "MyOJ · " + site;
        return new MailContent(code + " 是你的 MyOJ 验证码", text, html, Map.of("logo", LOGO));
    }

    private static String load(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("读不到邮件模板 " + path, e);
        }
    }
}
