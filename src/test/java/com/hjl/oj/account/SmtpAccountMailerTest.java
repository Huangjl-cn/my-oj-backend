package com.hjl.oj.account;

import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 在本机组一封完整的信（不连 SMTP，不发出去），看里面有什么
 */
class SmtpAccountMailerTest {

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

    private final List<MimeMessage> sent = new ArrayList<>();

    private final JavaMailSenderImpl sender = new JavaMailSenderImpl() {
        @Override
        public void send(MimeMessage mimeMessage) {
            sent.add(mimeMessage);
        }

        @Override
        public void send(MimeMessage... mimeMessages) {
            sent.addAll(Arrays.asList(mimeMessages));
        }
    };

    private SmtpAccountMailer mailer() {
        AccountProperties properties = new AccountProperties();
        properties.getMail().setFrom("noreply@mail.myoj.space");
        return new SmtpAccountMailer(sender, properties);
    }

    @Test
    void theCodeMailCarriesHtmlTextAndTheDuck() throws Exception {
        mailer().send("alice@qq.com", CodeMail.of(EmailCodes.Purpose.REGISTER, "482915", 10, "https://myoj.space"));
        assertEquals(1, sent.size());
        MimeMessage message = sent.get(0);
        message.saveChanges();

        assertEquals("482915 是你的 MyOJ 验证码", message.getSubject());
        InternetAddress from = (InternetAddress) message.getFrom()[0];
        assertEquals("noreply@mail.myoj.space", from.getAddress());
        assertEquals("MyOJ", from.getPersonal());
        assertEquals("alice@qq.com", message.getAllRecipients()[0].toString());

        List<Part> parts = new ArrayList<>();
        collect(message, parts);
        assertEquals(3, parts.size(), "纯文字、HTML、鸭鸭各一份");

        String text = (String) find(parts, "text/plain").getContent();
        assertTrue(text.startsWith("验证你的邮箱\n\n"), text);
        assertTrue(text.contains("\n482915\n"), text);

        String html = (String) find(parts, "text/html").getContent();
        assertTrue(html.contains(">482915</div>"), html);
        assertTrue(html.contains("src=\"cid:logo\""), html);

        Part logo = find(parts, "image/png");
        assertArrayEquals(new String[]{"<logo>"}, logo.getHeader("Content-ID"));
        assertEquals(Part.INLINE, logo.getDisposition());
        try (InputStream in = logo.getInputStream()) {
            assertArrayEquals(PNG_SIGNATURE, in.readNBytes(PNG_SIGNATURE.length));
        }
    }

    @Test
    void withoutHtmlItIsPlainText() throws Exception {
        mailer().send("alice@qq.com", new MailContent("标题", "正文", null, Map.of()));
        MimeMessage message = sent.get(0);
        message.saveChanges();
        assertTrue(message.isMimeType("text/plain"), message.getContentType());
        assertEquals("正文", message.getContent());
    }

    private static void collect(Part part, List<Part> leaves) throws MessagingException, IOException {
        if (part.isMimeType("multipart/*")) {
            Multipart multipart = (Multipart) part.getContent();
            for (int i = 0; i < multipart.getCount(); i++) {
                collect(multipart.getBodyPart(i), leaves);
            }
        } else {
            leaves.add(part);
        }
    }

    private static Part find(List<Part> parts, String type) throws MessagingException {
        for (Part part : parts) {
            if (part.isMimeType(type)) {
                return part;
            }
        }
        throw new AssertionError("信里没有 " + type);
    }
}
