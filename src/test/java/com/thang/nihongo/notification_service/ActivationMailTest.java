package com.thang.nihongo.notification_service;

import com.thang.nihongo.notification_service.model.MessageResponseUser;
import com.thang.nihongo.notification_service.service.*;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.thymeleaf.TemplateEngine;
import java.util.Properties;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ActivationMailTest {
    @Test void recoveryUsesAFragmentInsteadOfPuttingItsTokenIntoRequestQuery() throws Exception {
        var sender=mock(JavaMailSender.class);var templates=mock(TemplateEngine.class);var mime=new MimeMessage(Session.getInstance(new Properties()));
        when(sender.createMimeMessage()).thenReturn(mime);
        when(templates.process(eq("recover-password"),any(org.thymeleaf.context.IContext.class))).thenAnswer(call->{var context=(org.thymeleaf.context.IContext)call.getArgument(1);assertEquals("https://learn.example.test/recover-password#id=ticket&token=private%2Btoken",context.getVariable("url"));return "<p>Recovery</p>";});
        var service=new NotificationServiceImpl(sender,templates);ReflectionTestUtils.setField(service,"fromEmail","sender@example.test");ReflectionTestUtils.setField(service,"frontendUrl","https://learn.example.test");
        var message=new MessageResponseUser("user@example.test","User","User","owner",null);message.setPurpose("PASSWORD_RESET");message.setRecoveryId("ticket");message.setRecoveryToken("private+token");service.sendEmailActive(message);verify(sender).send(mime);assertTrue(mime.getSubject().contains("Đặt lại mật khẩu"));
    }
    @Test void activationUsesUtf8AndEncodesEveryLinkParameter() throws Exception {
        var sender = mock(JavaMailSender.class);
        var templates = mock(TemplateEngine.class);
        var mime = new MimeMessage(Session.getInstance(new Properties()));
        when(sender.createMimeMessage()).thenReturn(mime);
        when(templates.process(eq("active-account"), any(org.thymeleaf.context.IContext.class))).thenAnswer(call -> {
            var context = (org.thymeleaf.context.IContext) call.getArgument(1);
            assertEquals("http://localhost:5173/active?userId=id%26admin%3Dtrue&activeCode=a%2Bb&email=user%2Btag%40example.com", context.getVariable("url"));
            return "<p>Kích hoạt tài khoản 日本語</p>";
        });
        var service = new NotificationServiceImpl(sender, templates);
        ReflectionTestUtils.setField(service, "fromEmail", "sender@example.com");
        ReflectionTestUtils.setField(service, "frontendUrl", "http://localhost:5173/");
        service.sendEmailActive(new MessageResponseUser("user+tag@example.com", "user", "Người học", "id&admin=true", "a+b"));
        mime.saveChanges();
        assertTrue(mime.getContentType().toLowerCase(java.util.Locale.ROOT).contains("charset=utf-8"));
        assertEquals("<p>Kích hoạt tài khoản 日本語</p>", mime.getContent());
        verify(sender).send(mime);
    }

    @Test void smtpFailureReachesKafkaInsteadOfAcknowledgingSuccessfulDelivery() {
        var sender = mock(JavaMailSender.class);
        var templates = mock(TemplateEngine.class);
        when(templates.process(eq("active-account"), any(org.thymeleaf.context.IContext.class))).thenReturn("<p>Activation</p>");
        when(sender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        doThrow(new MailSendException("SMTP unavailable")).when(sender).send(any(MimeMessage.class));
        var service = new NotificationServiceImpl(sender, templates);
        ReflectionTestUtils.setField(service, "fromEmail", "test@example.com");
        ReflectionTestUtils.setField(service, "frontendUrl", "http://localhost:5173");
        var consumer = new KafkaService(service);
        var message = new MessageResponseUser("user@example.com", "user", "User", "id", "code");
        assertThrows(MailSendException.class, () -> consumer.receiveEmailActive(message));
    }
}
