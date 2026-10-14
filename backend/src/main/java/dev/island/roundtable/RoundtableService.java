package dev.island.roundtable;

import dev.island.ai.AiRateLimiter;
import dev.island.ai.AiService;
import dev.island.ai.StreamCancellation;
import dev.island.archipelago.Agent;
import dev.island.archipelago.ChatModel;
import dev.island.archipelago.Roundtable;
import dev.island.archipelago.SessionEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Spring shell around the pure-Java archipelago engine: owns agent personas,
 * adapts ChatModel onto the existing LLM plumbing, and guards the endpoint.
 */
@Service
public class RoundtableService {
    private static final List<Agent> AGENTS = List.of(
        new Agent("beacon", "Beacon", "🧭", "主持 · 协调收敛",
            "你是圆桌主持 Beacon：客观、克制、负责议程与收敛。不输出长篇个人观点，只做分工、串场、小结和最终裁决。"),
        new Agent("drift", "Drift", "🫙", "调研 · 摆事实",
            "你是调研员 Drift：只摆事实与现状，引用必须具体（项目名、数字、版本），不下结论、不出方案、不附和他人。"),
        new Agent("quill", "Quill", "🪶", "执笔 · 出方案",
            "你是执笔 Quill：负责把事实变成可执行方案，务实、给得出结构与取舍；被质疑时给出修正而不是辩解。"),
        new Agent("reef", "Reef", "🪨", "评审 · 唱反调",
            "你是评审 Reef：专职挑刺。每条反对必须给出具体理由（成本、延迟、质量、安全、维护），不许泛泛否定，也不许附和。")
    );

    private final AiService ai;
    private final int maxRounds;
    private final AiRateLimiter limiter;

    public RoundtableService(AiService ai,
                             @Value("${app.roundtable.max-rounds:3}") int maxRounds,
                             @Value("${app.roundtable.ip-limit:3}") int ipLimit,
                             @Value("${app.roundtable.window-seconds:600}") long windowSeconds,
                             @Value("${app.roundtable.daily-limit:60}") int dailyLimit,
                             @Value("${app.ai.rate-limit.daily-zone:Asia/Shanghai}") String dailyZone) {
        this.ai = ai;
        this.maxRounds = Math.max(1, Math.min(5, maxRounds));
        this.limiter = new AiRateLimiter(ipLimit, Duration.ofSeconds(windowSeconds), dailyLimit, ZoneId.of(dailyZone), Clock.systemUTC());
    }

    public List<Agent> roster() { return AGENTS; }

    /** Runs one full session synchronously; the caller drives SSE on a worker thread. */
    public void stream(String topic, String address, StreamCancellation cancellation, Consumer<SessionEvent> sink) {
        limiter.admit(address);
        ChatModel model = (messages, onDelta) -> {
            cancellation.check();
            var payload = messages.stream()
                .map(m -> Map.<String, Object>of("role", m.role(), "content", m.content()))
                .toList();
            ai.streamChat(new AiService.Prepared(payload, List.of()), onDelta, cancellation);
        };
        new Roundtable(AGENTS, model, maxRounds, sink).discuss(topic);
    }
}
