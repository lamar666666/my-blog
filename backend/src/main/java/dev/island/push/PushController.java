package dev.island.push;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/push")
public class PushController {
    private final PushService service;
    public PushController(PushService service) { this.service = service; }

    public record Keys(@NotBlank @Size(max = 255) String p256dh, @NotBlank @Size(max = 64) String auth) {}
    public record Subscribe(@NotBlank @Size(max = 768) String endpoint, @Valid Keys keys) {}
    public record Unsubscribe(@NotBlank @Size(max = 768) String endpoint) {}

    @GetMapping("/vapid") public Map<String, Object> vapid() {
        if (!service.enabled()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return Map.of("publicKey", service.publicKey());
    }

    @PostMapping("/subscribe") @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> subscribe(@Valid @RequestBody Subscribe input) {
        if (input.keys() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "missing keys");
        service.subscribe(input.endpoint(), input.keys().p256dh(), input.keys().auth());
        return Map.of("subscribed", true);
    }

    @DeleteMapping("/subscribe") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unsubscribe(@Valid @RequestBody Unsubscribe input) {
        service.unsubscribe(input.endpoint());
    }
}
