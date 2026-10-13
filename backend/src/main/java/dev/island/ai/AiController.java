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
    @PostMapping("/chat") public AiService.Result chat(@Valid @RequestBody Chat input, HttpServletRequest request) {
        return service.chat(input.messages(), request.getRemoteAddr(), input.article());
    }
    @PostMapping(path = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@Valid @RequestBody Chat input, HttpServletRequest request) {
        AiService.Prepared prepared = service.prepare(input.messages(), request.getRemoteAddr(), input.article());
        SseEmitter emitter = new SseEmitter(120000L);
        executor.execute(() -> {
            try {
                emitter.send(SseEmitter.event().name("meta").data(prepared.related(), MediaType.APPLICATION_JSON));
                service.streamChat(prepared, delta -> { try { emitter.send(SseEmitter.event().data(delta)); } catch (Exception e) { throw new RuntimeException(e); } });
                emitter.send(SseEmitter.event().name("done").data(""));
                emitter.complete();
            } catch (Exception e) {
                String message = e instanceof org.springframework.web.server.ResponseStatusException ex && ex.getReason() != null ? ex.getReason() : "AI 服务暂时不可用";
                try { emitter.send(SseEmitter.event().name("error").data(message)); } catch (Exception ignored) {}
                emitter.complete();
            }
        });
        return emitter;
    }
}
