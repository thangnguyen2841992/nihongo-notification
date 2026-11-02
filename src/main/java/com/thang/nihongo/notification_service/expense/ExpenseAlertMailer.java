package com.thang.nihongo.notification_service.expense;

import com.nihongo.events.BudgetAlertEvent;
import jakarta.mail.MessagingException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

@Service
public class ExpenseAlertMailer {
    private final JavaMailSender sender;
    private final TemplateEngine templates;
    private final String from;
    private final String frontend;

    public ExpenseAlertMailer(JavaMailSender sender, TemplateEngine templates,
                              @Value("${spring.mail.username}") String from, @Value("${app.frontend.url}") String frontend) {
        this.sender = sender; this.templates = templates; this.from = from; this.frontend = frontend;
    }

    public static String subject(BudgetAlertEvent event) {
        String month = YearMonth.parse(event.month()).format(DateTimeFormatter.ofPattern("MM/yyyy"));
        return BudgetAlertEvent.EXCEEDED.equals(event.type())
                ? "Bạn đã vượt hạn mức chi tiêu tháng " + month
                : "Bạn đã chi " + event.percent() + "% hạn mức tháng " + month;
    }

    public Context context(BudgetAlertEvent event) {
        NumberFormat money = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("vi-VN"));
        boolean exceeded = BudgetAlertEvent.EXCEEDED.equals(event.type());
        Context context = new Context(Locale.forLanguageTag("vi-VN"));
        context.setVariable("exceeded", exceeded);
        context.setVariable("title", subject(event));
        context.setVariable("month", YearMonth.parse(event.month()).format(DateTimeFormatter.ofPattern("MM/yyyy")));
        context.setVariable("total", money.format(event.totalSpent()));
        context.setVariable("limit", money.format(event.limitAmount()));
        context.setVariable("percent", event.percent());
        context.setVariable("warnPercent", event.warnPercent());
        context.setVariable("over", money.format(Math.max(0, event.totalSpent() - event.limitAmount())));
        context.setVariable("left", money.format(Math.max(0, event.limitAmount() - event.totalSpent())));
        context.setVariable("barWidth", Math.min(100, event.percent()));
        context.setVariable("expensesUrl", frontend.replaceAll("/+$", "") + "/user/expenses?month=" + event.month());
        return context;
    }

    public void send(BudgetAlertEvent event) throws MessagingException {
        if (event.email() == null) throw new IllegalArgumentException("Budget alert has no recipient");
        var message = sender.createMimeMessage();
        var helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
        helper.setFrom(from);
        helper.setTo(event.email());
        helper.setSubject(subject(event));
        helper.setText(templates.process("expense-budget-alert", context(event)), true);
        message.setHeader("X-Expense-Event-Id", event.eventId());
        // Synchronous: the inbox must not be marked sent before SMTP reports success.
        sender.send(message);
    }
}
