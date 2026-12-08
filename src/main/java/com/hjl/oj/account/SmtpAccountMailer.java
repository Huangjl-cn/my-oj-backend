package com.hjl.oj.account;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.apache.commons.lang3.StringUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 线上：经 SMTP 发（阿里云邮件推送，服务器、端口、账号在 application-prod.yml 的 spring.mail.*，
 * 密码来自环境变量 MAIL_PASSWORD）。超时在 spring.mail.properties 里设，发不出去抛异常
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
    public void send(String to, String subject, String text) {
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(new InternetAddress(properties.getMail().getFrom(), properties.getMail().getFromName(),
                    StandardCharsets.UTF_8.name()));
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(text, false);
            sender.send(message);
        } catch (Exception e) {
            throw new IllegalStateException("邮件发送失败", e);
        }
    }
}
