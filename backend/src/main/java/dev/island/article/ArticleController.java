package dev.island.article;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class ArticleController {
    private final ArticleService service;
    public ArticleController(ArticleService service) { this.service = service; }
    @GetMapping("/articles")
    public ArticleService.ArticlePage articles(@RequestParam(required=false) String q, @RequestParam(required=false) String category, @RequestParam(required=false) String tag, @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="12") int size, @RequestParam(defaultValue="false") boolean featured) {
        return service.list(q, category, tag, page, size, false, featured);
    }
    @GetMapping("/articles/{slug}") public Article article(@PathVariable String slug) { return service.publicArticle(slug); }
    @GetMapping("/articles/{slug}/related") public List<Article> related(@PathVariable String slug) { return service.related(slug); }
    @GetMapping("/categories") public List<String> categories() { return service.categories(); }
    @GetMapping("/tags") public List<String> tags() { return service.tags(); }
    @GetMapping("/admin/articles")
    public ArticleService.ArticlePage adminArticles(@RequestParam(required=false) String q, @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="30") int size) { return service.list(q, null, page, size, true, false); }
    @GetMapping("/admin/articles/{id}") public Article adminArticle(@PathVariable long id) { return service.find(id); }
    @PostMapping("/admin/articles") @ResponseStatus(HttpStatus.CREATED)
    public Article create(@Valid @RequestBody ArticleInput input) { return service.save(null, input); }
    @PutMapping("/admin/articles/{id}") public Article update(@PathVariable long id, @Valid @RequestBody ArticleInput input) { return service.save(id, input); }
    @DeleteMapping("/admin/articles/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) { service.delete(id); }
    @GetMapping("/admin/articles/{id}/revisions") public List<ArticleRevision> revisions(@PathVariable long id) { return service.revisions(id); }
    @PostMapping("/admin/articles/{id}/revisions/{revisionId}/restore") public Article restore(@PathVariable long id, @PathVariable long revisionId) { return service.restoreRevision(id, revisionId); }
}
