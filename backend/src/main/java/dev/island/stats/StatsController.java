package dev.island.stats;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class StatsController {
    private final StatsService service;
    public StatsController(StatsService service) { this.service = service; }

    public record Track(@NotBlank @Size(max = 200) String path) {}

    @PostMapping("/track") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void track(@Valid @RequestBody Track input, HttpServletRequest request) {
        service.track(input.path(), request.getRemoteAddr(), request.getHeader("User-Agent"));
    }

    @GetMapping("/admin/stats") public StatsService.Dashboard dashboard() { return service.dashboard(); }
}
