package dev.island.roundtable;

import dev.island.ai.StreamCancellation;
import dev.island.archipelago.SessionEvent;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/roundtable")
public class RoundtableController {
    private final RoundtableService service;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public RoundtableController(RoundtableService service) { this.service = service; }

    public record Topic(@NotBlank @Size(max = 200) String topic) {
        @com.fasterxml.jackson.annotation.JsonAnySetter public void unknown(String key, Object value) { throw new IllegalArgumentException("未知请求字段"); }
    }

    @GetMapping("/agents")
    public Object agents() {
        return service.roster().stream().map(a -> Map.of("id", a.id(), "name", a.name(), "icon", a.icon(), "role", a.role())).toList();
    }

    @PostMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody Topic input, HttpServletRequest request) {
        SseEmitter emitter = new SseEmitter(600_000L);
        StreamCancellation cancellation = new StreamCancellation();
        emitter.onTimeout(cancellation::cancel);
        emitter.onError(error -> cancellation.cancel());
        emitter.onCompletion(cancellation::cancel);
        cancellation.deadline(Duration.ofMinutes(8));
        cancellation.attachWorker(executor.submit(() -> {
            try {
                cancellation.check();
                service.stream(input.topic(), request.getRemoteAddr(), cancellation, event -> {
                    try { emit(emitter, event); } catch (Exception e) { throw new RuntimeException(e); }
                });
                emitter.complete();
            } catch (Exception e) {
                String message = cancellation.isTimedOut() ? "圆桌讨论超时，请稍后再试"
                    : e instanceof org.springframework.web.server.ResponseStatusException ex && ex.getReason() != null ? ex.getReason()
                    : "圆桌讨论暂时不可用";
                if (!cancellation.isCancelled() || cancellation.isTimedOut())
                    try { emitter.send(SseEmitter.event().name("error").data(message)); } catch (Exception ignored) {}
                emitter.complete();
            } finally { cancellation.cancel(); }
        }));
        // Keepalive comments prevent upstream-proxy idle timeouts during marker-holdback pauses.
        executor.submit(() -> {
            try {
                while (true) {
                    Thread.sleep(15_000);
                    emitter.send(SseEmitter.event().comment("hb"));
                }
            } catch (Exception ignored) {}
        });
        return emitter;
    }

    private static void emit(SseEmitter emitter, SessionEvent event) throws java.io.IOException {
        switch (event) {
            case SessionEvent.Round r -> emitter.send(SseEmitter.event().name("round").data(Map.of("n", r.n()), MediaType.APPLICATION_JSON));
            case SessionEvent.Think t -> emitter.send(SseEmitter.event().name("think").data(Map.of("agent", t.agent()), MediaType.APPLICATION_JSON));
            case SessionEvent.Speak s -> emitter.send(SseEmitter.event().name("speak").data(Map.of("agent", s.agent(), "round", s.round(), "moderator", s.moderator()), MediaType.APPLICATION_JSON));
            case SessionEvent.Delta d -> emitter.send(SseEmitter.event().name("delta").data(Map.of("agent", d.agent(), "text", d.text()), MediaType.APPLICATION_JSON));
            case SessionEvent.Spoke s -> emitter.send(SseEmitter.event().name("spoke").data(Map.of("agent", s.agent()), MediaType.APPLICATION_JSON));
            case SessionEvent.Note n -> emitter.send(SseEmitter.event().name("note").data(Map.of("section", n.section().name(), "agent", n.agent(), "text", n.text()), MediaType.APPLICATION_JSON));
            case SessionEvent.Verdict v -> emitter.send(SseEmitter.event().name("verdict").data(v.text()));
            case SessionEvent.Done ignored -> emitter.send(SseEmitter.event().name("done").data(""));
            case SessionEvent.Failed f -> emitter.send(SseEmitter.event().name("error").data(f.reason()));
        }
    }
}
