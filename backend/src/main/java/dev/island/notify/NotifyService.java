package dev.island.notify;

import dev.island.push.PushService;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class NotifyService {
    private static final Logger log = LoggerFactory.getLogger(NotifyService.class);
    private final String webhookUrl;
    private final String siteUrl;
    private final String mailTo;
    private final String mailFrom;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final PushService push;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public NotifyService(@Value("${app.notify.webhook-url:}") String webhookUrl,
                         @Value("${app.notify.mail-to:}") String mailTo,
                         @Value("${spring.mail.username:}") String mailFrom,
                         @Value("${app.site-url:https://www.lamarlog.cn}") String siteUrl,
                         ObjectProvider<JavaMailSender> mailSender,
                         PushService push) {
        this.webhookUrl = webhookUrl == null ? "" : webhookUrl.trim();
        this.mailTo = mailTo == null ? "" : mailTo.trim();
        this.mailFrom = mailFrom == null ? "" : mailFrom.trim();
        this.siteUrl = siteUrl;
        this.mailSender = mailSender;
        this.push = push;
    }

    @Async
    public void comment(String slug, String articleTitle, String nickname, String content) {
        String title = "孤岛新评论 · " + nickname;
        String body = "文章：" + articleTitle + "\n内容：" + (content.length() > 200 ? content.substring(0, 200) + "…" : content)
            + "\n链接：" + siteUrl + "/articles/" + slug;
        sendWebhook(title, body);
        sendMail(title, body);
        push.broadcast(title, "《" + articleTitle + "》："
            + (content.length() > 60 ? content.substring(0, 60) + "…" : content), "/admin");
    }

    private void sendWebhook(String title, String body) {
        if (webhookUrl.isBlank()) return;
        try {
            HttpRequest request;
            if (webhookUrl.contains("ftqq.com") || webhookUrl.contains("sct.")) {
                String form = "title=" + encode(title) + "&desp=" + encode(body);
                request = HttpRequest.newBuilder(URI.create(webhookUrl)).timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form)).build();
            } else {
                String jsonBody = "{\"title\":\"" + escape(title) + "\",\"content\":\"" + escape(body) + "\"}";
                request = HttpRequest.newBuilder(URI.create(webhookUrl)).timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(jsonBody)).build();
            }
            int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status >= 400) log.warn("comment notify webhook status {}", status);
        } catch (Exception e) { log.warn("comment notify failed: {}", e.toString()); }
    }

    private void sendMail(String title, String body) {
        if (mailTo.isBlank() || mailFrom.isBlank()) return;
        JavaMailSender sender = mailSender.getIfAvailable();
        if (sender == null) return;
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(mailFrom);
            message.setTo(mailTo);
            message.setSubject(title);
            message.setText(body);
            sender.send(message);
        } catch (Exception e) { log.warn("comment mail failed: {}", e.toString()); }
    }

    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
    }
}
