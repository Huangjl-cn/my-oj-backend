package com.hjl.oj.account;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.apache.commons.lang3.StringUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 线上：经 SMTP 发（阿里云邮件推送，服务器、端口、账号在 application-prod.yml 的 spring.mail.*，
 * 密码来自环境变量 MAIL_PASSWORD）。有 HTML 版时发 HTML + 纯文字两份，图片作为附件嵌在信里。
 * 超时在 spring.mail.properties 里设，发不出去抛异常
 */
@Component
@ConditionalOnProperty(prefix = "account.mail", name = "mode", havingValue = "smtp")
public class SmtpAccountMailer implements AccountMailer {

    private final JavaMailSender sender;

    private final AccountProperties properties;

    public SmtpAccountMailer(JavaMailSender sender, AccountProperties properties) {
        if (StringUtils.isBlank(properties.getMail().getFrom())) {
            throw new IllegalStateException("account.mail.mode=smtp 时必须配置发件地址 account.mail.from");
        }
        this.sender = sender;
        this.properties = properties;
    }

    @Override
    public void send(String to, MailContent mail) {
        try {
            MimeMessage message = sender.createMimeMessage();
            boolean html = mail.html() != null;
            MimeMessageHelper helper = new MimeMessageHelper(message, html, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(properties.getMail().getFrom(), properties.getMail().getFromName(),
                    StandardCharsets.UTF_8.name()));
            helper.setTo(to);
            helper.setSubject(mail.subject());
            if (html) {
                helper.setText(mail.text(), mail.html());
                // 图片要在 setText 之后加，有的邮箱才认得出 cid
                for (Map.Entry<String, String> image : mail.inlineImages().entrySet()) {
                    helper.addInline(image.getKey(), new ClassPathResource(image.getValue()),
                            URLConnection.guessContentTypeFromName(image.getValue()));
                }
            } else {
                helper.setText(mail.text(), false);
            }
            sender.send(message);
        } catch (Exception e) {
            throw new IllegalStateException("邮件发送失败", e);
        }
    }
}
