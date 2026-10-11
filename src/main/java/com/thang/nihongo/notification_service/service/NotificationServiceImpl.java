package com.thang.nihongo.notification_service.service;

import com.thang.nihongo.notification_service.model.MessageResponseUser;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Service
@Slf4j
public class NotificationServiceImpl implements INotificationService {
    private final JavaMailSender javaMailSender;
    private final TemplateEngine templateEngine;

    @Value("${spring.mail.username}")
    private String fromEmail;

    @Value("${app.frontend.url}")
    private String frontendUrl;

    public NotificationServiceImpl(JavaMailSender javaMailSender, TemplateEngine templateEngine) {
        this.javaMailSender = javaMailSender;
        this.templateEngine = templateEngine;
    }

    public void sendEmailActive(MessageResponseUser msg) throws MessagingException {
        if ("PASSWORD_RESET".equals(msg.getPurpose())) {
            String url = frontendUrl.replaceAll("/+$", "") + "/recover-password#id="
                    + URLEncoder.encode(msg.getRecoveryId(), StandardCharsets.UTF_8) + "&token="
                    + URLEncoder.encode(msg.getRecoveryToken(), StandardCharsets.UTF_8);
            Context recovery = new Context(); recovery.setVariable("name", msg.getToUserFullName()); recovery.setVariable("url", url);
            sendMail(msg.getToUserEmail(), "Đặt lại mật khẩu Nihongo", templateEngine.process("recover-password", recovery));
            return;
        }
        String subject = "Kích hoạt tài khoản của bạn tại Japanese App";

        String url = frontendUrl.replaceAll("/+$", "") + "/active?"
                + "userId=" + URLEncoder.encode(msg.getToUserId(), StandardCharsets.UTF_8)
                + "&activeCode=" + URLEncoder.encode(msg.getActiveCode(), StandardCharsets.UTF_8)
                + "&email=" + URLEncoder.encode(msg.getToUserEmail(), StandardCharsets.UTF_8);

        Context context = new Context();
        context.setVariable("name", msg.getToUserFullName());
        context.setVariable("url", url);

        String html = templateEngine.process("active-account", context);

        sendMail(msg.getToUserEmail(), subject, html);
    }

    private void sendMail(String toEmail, String subject, String text) throws MessagingException {
        MimeMessage message = javaMailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(fromEmail);
            helper.setTo(toEmail);
            helper.setText(text, true);
            helper.setSubject(subject);
        } catch (MessagingException e) {
            log.error("Send mail failed to {}", toEmail, e);
            throw e;
        }
        this.javaMailSender.send(message);
    }
}
