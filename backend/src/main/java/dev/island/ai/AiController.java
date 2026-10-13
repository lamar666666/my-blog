package dev.island.ai;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ai")
public class AiController {
    private final AiService service;
    public AiController(AiService service) { this.service = service; }
    public record Message(@NotBlank @Pattern(regexp="user|assistant") String role, @NotBlank @Size(max=2000) String content) {}
    public record Chat(@NotEmpty @Size(max=10) List<@Valid Message> messages, @Pattern(regexp="[a-zA-Z0-9-]{1,160}") String article) {}
    @PostMapping("/chat") public AiService.Result chat(@Valid @RequestBody Chat input, HttpServletRequest request) {
        return service.chat(input.messages(), request.getRemoteAddr(), input.article());
    }
}
