package dev.island.ai;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ai")
public class AiController {
    private final AiService service;
    public AiController(AiService service) { this.service = service; }
    public record Chat(@NotBlank @Size(max=300) String message) {}
    @PostMapping("/chat") public AiService.Result chat(@Valid @RequestBody Chat input, HttpServletRequest request) {
        return service.chat(input.message().trim(), request.getRemoteAddr());
    }
}
