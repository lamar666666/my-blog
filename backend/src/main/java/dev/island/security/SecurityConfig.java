package dev.island.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

@Configuration
public class SecurityConfig {
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }
    @Bean UserDetailsService users(PasswordEncoder encoder, @Value("${app.admin.username}") String username, @Value("${app.admin.password}") String password) {
        if (password.length() < 8) throw new IllegalArgumentException("管理员密码至少 8 位");
        return new InMemoryUserDetailsManager(User.withUsername(username).password(encoder.encode(password)).roles("ADMIN").build());
    }
    @Bean HttpSessionSecurityContextRepository contextRepository() { return new HttpSessionSecurityContextRepository(); }
    @Bean SecurityFilterChain security(HttpSecurity http, HttpSessionSecurityContextRepository repository) throws Exception {
        return http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/mcp").permitAll()
                .requestMatchers(HttpMethod.POST,"/api/ai/graph/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/ai/chat", "/api/ai/chat/stream", "/api/ai/actions", "/api/ai/turn", "/api/roundtable/stream", "/api/track", "/api/tts", "/api/articles/*/comments", "/api/articles/*/annotations").permitAll()
                .requestMatchers("/api/auth/login", "/api/auth/logout", "/error").permitAll()
                .anyRequest().denyAll())
            // Install headers before asynchronous SSE writers can commit the
            // response, avoiding concurrent mutation in the header writer.
            .headers(headers -> headers.withObjectPostProcessor(new org.springframework.security.config.ObjectPostProcessor<org.springframework.security.web.header.HeaderWriterFilter>() {
                @Override public <O extends org.springframework.security.web.header.HeaderWriterFilter> O postProcess(O filter) {
                    filter.setShouldWriteHeadersEagerly(true);return filter;
                }
            }))
            .csrf(csrf -> csrf.csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                .ignoringRequestMatchers("/api/mcp"))
            .securityContext(ctx -> ctx.securityContextRepository(repository))
            .exceptionHandling(errors -> errors.authenticationEntryPoint((req,res,e) -> { res.setStatus(401); res.setContentType("application/json;charset=UTF-8"); res.getWriter().write("{\"message\":\"请先登录\"}"); })
                .accessDeniedHandler((req,res,e) -> { res.setStatus(403); res.setContentType("application/json;charset=UTF-8");
                    boolean csrfError=e instanceof org.springframework.security.web.csrf.CsrfException;
                    res.getWriter().write(csrfError?"{\"code\":\"CSRF_INVALID\",\"message\":\"安全令牌已过期，请重试\"}":"{\"code\":\"ACCESS_DENIED\",\"message\":\"没有执行此操作的权限\"}"); }))
            .logout(logout -> logout.logoutUrl("/api/auth/logout").logoutSuccessHandler((req,res,a) -> res.setStatus(204)))
            .build();
    }
}
