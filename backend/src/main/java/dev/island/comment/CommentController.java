package dev.island.comment;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class CommentController {
    private final CommentService service;
    public CommentController(CommentService service) { this.service = service; }

    public record NewComment(@NotBlank @Size(max=30) String nickname,
                             @NotBlank @Size(max=500) String content,
                             Long parentId) {}

    @GetMapping("/articles/{slug}/comments")
    public List<Comment> list(@PathVariable String slug) { return service.list(slug); }

    @PostMapping("/articles/{slug}/comments") @ResponseStatus(HttpStatus.CREATED)
    public Comment create(@PathVariable String slug, @Valid @RequestBody NewComment input, HttpServletRequest request) {
        return service.create(slug, input.nickname(), input.content(), input.parentId(), request.getRemoteAddr());
    }

    @GetMapping("/admin/comments")
    public List<Comment> recent() { return service.recent(100); }

    @DeleteMapping("/admin/comments/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable long id) { service.remove(id); }
}
