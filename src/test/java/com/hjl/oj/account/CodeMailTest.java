package com.hjl.oj.account;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodeMailTest {

    private static final Map<EmailCodes.Purpose, String[]> WORDS = Map.of(
            EmailCodes.Purpose.REGISTER, new String[]{"验证你的邮箱", "你正在注册 MyOJ 账号，把验证码填到页面上："},
            EmailCodes.Purpose.RESET, new String[]{"重置密码", "你正在找回 MyOJ 账号的密码，把验证码填到页面上："},
            EmailCodes.Purpose.BIND, new String[]{"绑定邮箱", "你正在给 MyOJ 账号绑定这个邮箱，把验证码填到页面上："});

    @Test
    void everyPurposeFillsTheTemplate() {
        for (EmailCodes.Purpose purpose : EmailCodes.Purpose.values()) {
            MailContent mail = CodeMail.of(purpose, "482915", 10, "https://myoj.space");
            String title = WORDS.get(purpose)[0];
            String lead = WORDS.get(purpose)[1];
            assertEquals("482915 是你的 MyOJ 验证码", mail.subject());

            String html = mail.html();
            assertTrue(html.contains("<title>" + title + "</title>"), purpose + html);
            assertTrue(html.contains(">" + title + "</td>"), purpose + html);
            assertTrue(html.contains(">" + lead + "</td>"), purpose + html);
            assertTrue(html.contains(">482915</div>"), purpose + html);
            assertTrue(html.contains("10 分钟内有效，不要告诉别人。"), purpose + html);
            assertTrue(html.contains("<a href=\"https://myoj.space\""), html);
            assertTrue(html.contains(">myoj.space</a>"), html);
            assertTrue(html.contains("src=\"cid:logo\""), html);
            assertFalse(html.contains("{{") || html.contains("}}"), html);
            assertFalse(html.contains("<!--"), html);

            String text = mail.text();
            assertTrue(text.startsWith(title + "\n\n" + lead + "\n\n482915\n\n"), text);
            assertTrue(text.contains("10 分钟内有效，不要告诉别人。"), text);
            assertTrue(text.endsWith("MyOJ · https://myoj.space"), text);
        }
    }

    @Test
    void theDuckIsAttachedFromTheClasspath() {
        MailContent mail = CodeMail.of(EmailCodes.Purpose.REGISTER, "000123", 10, "https://myoj.space");
        assertEquals(Map.of("logo", "mail/logo.png"), mail.inlineImages());
        assertTrue(new ClassPathResource("mail/logo.png").exists());
    }

    @Test
    void minutesAndSiteComeFromTheCaller() {
        MailContent mail = CodeMail.of(EmailCodes.Purpose.RESET, "000123", 5, "http://localhost:5173/");
        assertTrue(mail.html().contains("5 分钟内有效"), mail.html());
        assertTrue(mail.html().contains("<a href=\"http://localhost:5173\""), mail.html());
        assertTrue(mail.html().contains(">localhost:5173</a>"), mail.html());
        assertTrue(mail.text().endsWith("MyOJ · http://localhost:5173"), mail.text());
    }

    @Test
    void valuesAreEscaped() {
        MailContent mail = CodeMail.of(EmailCodes.Purpose.REGISTER, "000123", 10, "https://a.com/?x=<b>&y=\"1\"");
        assertFalse(mail.html().contains("<b>"), mail.html());
        assertTrue(mail.html().contains("&lt;b&gt;&amp;y=&quot;1&quot;"), mail.html());
    }
}
