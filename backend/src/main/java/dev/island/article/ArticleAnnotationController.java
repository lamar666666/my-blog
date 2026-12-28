package dev.island.article;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class ArticleAnnotationController {
    private final ArticleAnnotationService service;
    public ArticleAnnotationController(ArticleAnnotationService service) { this.service = service; }

    public record NewAnnotation(@NotBlank @Size(max = 30) String nickname,
                                @NotBlank @Size(max = 500) String note,
                                @Size(max = 300) String quote,
                                Integer paragraphIndex) {}

    @GetMapping("/articles/{slug}/annotations")
    public List<ArticleAnnotation> list(@PathVariable String slug) { return service.list(slug); }

    @PostMapping("/articles/{slug}/annotations") @ResponseStatus(HttpStatus.CREATED)
    public ArticleAnnotation create(@PathVariable String slug, @Valid @RequestBody NewAnnotation input, HttpServletRequest request) {
        return service.create(slug, input.paragraphIndex() == null ? 0 : input.paragraphIndex(), input.quote(), input.note(), input.nickname(), request.getRemoteAddr());
    }

    @GetMapping("/admin/annotations")
    public List<ArticleAnnotation> recent(@RequestParam(defaultValue = "100") int size) { return service.recent(size); }

    @DeleteMapping("/admin/annotations/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable long id) { service.remove(id); }
}
