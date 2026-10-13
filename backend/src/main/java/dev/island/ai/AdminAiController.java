package dev.island.ai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/ai")
public class AdminAiController {
    private final AiService service;
    public AdminAiController(AiService service) { this.service = service; }

    public record Assist(@NotBlank @Pattern(regexp="outline|polish|tags|title") String action,
                         @Size(max=200) String title,
                         @Size(max=20000) String content) {}
    public record AssistResult(String text) {}

    @PostMapping("/assist") public AssistResult assist(@Valid @RequestBody Assist input) {
        return new AssistResult(service.assist(input.action(), input.title(), input.content()));
    }

    @RestControllerAdvice static class Errors {
        @ExceptionHandler(IllegalArgumentException.class)
        @ResponseStatus(HttpStatus.BAD_REQUEST) Map<String,String> bad(IllegalArgumentException e) { return Map.of("message", e.getMessage()); }
    }
}
