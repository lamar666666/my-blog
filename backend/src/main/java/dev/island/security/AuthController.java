package dev.island.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final UserDetailsService users;
    private final PasswordEncoder encoder;
    private final HttpSessionSecurityContextRepository repository;
    private final java.util.concurrent.ConcurrentHashMap<String, Attempt> attempts = new java.util.concurrent.ConcurrentHashMap<>();
    private record Attempt(int count, long since) {}
    public AuthController(UserDetailsService users, PasswordEncoder encoder, HttpSessionSecurityContextRepository repository) { this.users = users; this.encoder = encoder; this.repository = repository; }
    public record Login(@NotBlank @Size(max=64) String username, @NotBlank @Size(max=72) String password) {}
    @GetMapping("/csrf") public Map<String,String> csrf(CsrfToken token) { return Map.of("token", token.getToken(), "headerName", token.getHeaderName()); }
    @GetMapping("/me") public Map<String,Object> me(Authentication auth) {
        boolean authenticated = auth != null && auth.isAuthenticated() && !auth.getName().equals("anonymousUser");
        return Map.of("authenticated", authenticated, "username", authenticated ? auth.getName() : "");
    }
    @PostMapping("/login") public Map<String,Object> login(@Valid @RequestBody Login input, HttpServletRequest request, HttpServletResponse response) {
        if (input.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "密码 UTF-8 编码不能超过 72 字节");
        String address = request.getRemoteAddr(); long now = System.currentTimeMillis();
        attempts.entrySet().removeIf(e -> now - e.getValue().since() > 300000);
        Attempt attempt = attempts.compute(address, (key, previous) -> previous == null ? new Attempt(1, now) : new Attempt(previous.count() + 1, previous.since()));
        if (attempt.count() > 10) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "登录尝试过多，请五分钟后重试");
        org.springframework.security.core.userdetails.UserDetails user;
        try { user = users.loadUserByUsername(input.username()); }
        catch (org.springframework.security.core.userdetails.UsernameNotFoundException e) { encoder.matches(input.password(), encoder.encode("dummy-login-password")); throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户名或密码错误"); }
        if (!encoder.matches(input.password(), user.getPassword())) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户名或密码错误");
        attempts.remove(address);
        request.getSession(); request.changeSessionId();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(user, null, user.getAuthorities()));
        SecurityContextHolder.setContext(context); repository.saveContext(context, request, response);
        return Map.of("authenticated", true, "username", user.getUsername());
    }
}
