package dev.island.ai;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/ai")
public class AiController {
    private final AiService service;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    public AiController(AiService service) { this.service = service; }
    public record Message(@NotBlank @Pattern(regexp="user|assistant") String role, @NotBlank @Size(max=2000) String content) {}
    public record Chat(@NotEmpty @Size(max=10) List<@Valid Message> messages, @Pattern(regexp="[a-zA-Z0-9-]{1,160}") String article) {}
    public record Actions(@NotBlank @Size(max=500) String message, @Pattern(regexp="[a-zA-Z0-9-]{1,160}") String article) {}
    @PostMapping("/actions") public AiService.ActionPlan actions(@Valid @RequestBody Actions input, HttpServletRequest request) {
        return service.planActions(input.message(), request.getRemoteAddr(), input.article());
    }
    @PostMapping("/chat") public AiService.Result chat(@Valid @RequestBody Chat input, HttpServletRequest request) {
        return service.chat(input.messages(), request.getRemoteAddr(), input.article());
    }
    @PostMapping(path = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody Chat input, HttpServletRequest request) {
        service.validateChat(input.messages(), request.getRemoteAddr());
        SseEmitter emitter = new SseEmitter(120000L);
        StreamCancellation cancellation = new StreamCancellation();
        emitter.onTimeout(cancellation::cancel);
        emitter.onError(error -> cancellation.cancel());
        emitter.onCompletion(cancellation::cancel);
        cancellation.deadline(java.time.Duration.ofSeconds(120));
        cancellation.attachWorker(executor.submit(() -> {
            try {
                cancellation.check();
                emitter.send(SseEmitter.event().name("progress").data(java.util.Map.of("stage", "retrieving", "message", "正在检索已发布文章…"), MediaType.APPLICATION_JSON));
                AiService.Prepared prepared = service.prepareValidated(input.messages(), input.article());
                cancellation.check();
                emitter.send(SseEmitter.event().name("meta").data(prepared.related(), MediaType.APPLICATION_JSON));
                emitter.send(SseEmitter.event().name("progress").data(java.util.Map.of("stage", "generating", "message", "正在结合检索内容生成回答…"), MediaType.APPLICATION_JSON));
                service.streamChat(prepared, delta -> { try { cancellation.check(); emitter.send(SseEmitter.event().data(delta)); } catch (Exception e) { throw new RuntimeException(e); } }, cancellation);
                cancellation.check();
                emitter.send(SseEmitter.event().name("done").data(""));
                emitter.complete();
            } catch (Exception e) {
                String message = cancellation.isTimedOut() ? "AI 响应超时，请稍后再试" : e instanceof org.springframework.web.server.ResponseStatusException ex && ex.getReason() != null ? ex.getReason() : "AI 服务暂时不可用";
                if (!cancellation.isCancelled() || cancellation.isTimedOut())
                    try { emitter.send(SseEmitter.event().name("error").data(message)); } catch (Exception ignored) {}
                emitter.complete();
            } finally { cancellation.cancel(); }
        }));
        return emitter;
    }
}
