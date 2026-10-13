package dev.island.push;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import jakarta.annotation.PostConstruct;
import java.security.Security;
import java.time.Instant;
import nl.martijndwars.webpush.Notification;
import org.apache.http.HttpResponse;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Service
public class PushService {
    private static final Logger log = LoggerFactory.getLogger(PushService.class);

    private final PushSubscriptionMapper subscriptions;
    private final String publicKey;
    private final String privateKey;
    private final String subject;
    private nl.martijndwars.webpush.PushService sender;

    public PushService(PushSubscriptionMapper subscriptions,
                       @Value("${app.push.public-key:}") String publicKey,
                       @Value("${app.push.private-key:}") String privateKey,
                       @Value("${app.push.subject:https://www.lamarlog.cn}") String subject) {
        this.subscriptions = subscriptions;
        this.publicKey = publicKey == null ? "" : publicKey.trim();
        this.privateKey = privateKey == null ? "" : privateKey.trim();
        this.subject = subject == null || subject.isBlank() ? "https://www.lamarlog.cn" : subject.trim();
    }

    @PostConstruct
    void init() {
        if (!enabled()) return;
        try {
            Security.addProvider(new BouncyCastleProvider());
            sender = new nl.martijndwars.webpush.PushService(publicKey, privateKey, subject);
        } catch (Exception e) {
            log.warn("web push init failed: {}", e.toString());
        }
    }

    public boolean enabled() { return !publicKey.isBlank() && !privateKey.isBlank(); }
    public String publicKey() { return publicKey; }

    public void subscribe(String endpoint, String p256dh, String auth) {
        PushSubscription row = new PushSubscription();
        row.endpoint = endpoint; row.p256dh = p256dh; row.auth = auth; row.createdAt = Instant.now();
        try {
            subscriptions.delete(new QueryWrapper<PushSubscription>().eq("endpoint", endpoint));
            subscriptions.insert(row);
        } catch (Exception e) { log.warn("push subscribe failed: {}", e.toString()); }
    }

    public void unsubscribe(String endpoint) {
        try { subscriptions.delete(new QueryWrapper<PushSubscription>().eq("endpoint", endpoint)); }
        catch (Exception ignored) {}
    }

    @Async
    public void broadcast(String title, String body, String url) {
        if (!enabled() || sender == null) return;
        String payload = "{\"title\":\"" + esc(title) + "\",\"body\":\"" + esc(body) + "\",\"url\":\"" + esc(url) + "\"}";
        for (PushSubscription sub : subscriptions.selectList(null)) {
            try {
                Notification notification = new Notification(sub.endpoint, sub.p256dh, sub.auth,
                    payload.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                HttpResponse response = sender.send(notification);
                int status = response.getStatusLine().getStatusCode();
                if (status == 404 || status == 410) {
                    unsubscribe(sub.endpoint);
                    log.info("push subscription expired, removed");
                } else if (status >= 400) {
                    log.warn("web push status {}", status);
                }
            } catch (Exception e) { log.warn("web push failed: {}", e.toString()); }
        }
    }

    private static String esc(String v) {
        return v == null ? "" : v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ");
    }
}
