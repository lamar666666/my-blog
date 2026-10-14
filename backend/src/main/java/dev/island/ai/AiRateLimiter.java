package dev.island.ai;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Atomic admission: denied attempts consume neither the rolling allowance nor daily budget. */
public final class AiRateLimiter {
    private final int ipLimit;
    private final long windowMillis;
    private final int dailyLimit;
    private final ZoneId dailyZone;
    private final Clock clock;
    private final Map<String, ArrayDeque<Long>> admissions = new HashMap<>();
    private LocalDate day;
    private int dailyCount;

    public AiRateLimiter(int ipLimit, Duration window, int dailyLimit, ZoneId dailyZone, Clock clock) {
        if (ipLimit < 1 || window.toMillis() < 1 || dailyLimit < 1) {
            throw new IllegalArgumentException("AI quotas must be positive");
        }
        this.ipLimit = ipLimit;
        this.windowMillis = window.toMillis();
        this.dailyLimit = dailyLimit;
        this.dailyZone = dailyZone;
        this.clock = clock;
    }

    public synchronized void admit(String address) {
        Instant instant = clock.instant();
        long now = instant.toEpochMilli();
        LocalDate today = instant.atZone(dailyZone).toLocalDate();
        if (!today.equals(day)) {
            day = today;
            dailyCount = 0;
        }
        admissions.values().removeIf(queue -> {
            while (!queue.isEmpty() && now - queue.peekFirst() >= windowMillis) queue.removeFirst();
            return queue.isEmpty();
        });
        var queue = admissions.get(address);
        long ipWait = queue != null && queue.size() >= ipLimit ? queue.peekFirst() + windowMillis - now : 0;
        long dailyWait = dailyCount >= dailyLimit
            ? today.plusDays(1).atStartOfDay(dailyZone).toInstant().toEpochMilli() - now : 0;
        if (ipWait > 0 || dailyWait > 0) {
            long seconds = Math.max(1, (Math.max(ipWait, dailyWait) + 999) / 1000);
            String reason = dailyWait > 0
                ? "今日问答额度已用完，请在 " + seconds + " 秒后再来"
                : "问得太频繁了，请在 " + seconds + " 秒后再试";
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, reason) {
                @Override public HttpHeaders getHeaders() {
                    var headers = new HttpHeaders();
                    headers.set(HttpHeaders.RETRY_AFTER, Long.toString(seconds));
                    return headers;
                }
            };
        }
        admissions.computeIfAbsent(address, key -> new ArrayDeque<>()).addLast(now);
        dailyCount++;
    }
}
