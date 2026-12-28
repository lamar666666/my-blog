package dev.island.ai;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/**
 * 文章语音朗读：调用内部神经网络 TTS 服务（Edge TTS）合成 MP3，并按文本哈希落盘缓存。
 * 同一段文字 + 声音只合成一次，之后直接读缓存；前端逐段请求、逐段播放。
 */
@RestController
@RequestMapping("/api/tts")
public class TtsController {
    private static final Logger log = LoggerFactory.getLogger(TtsController.class);
    private static final Set<String> VOICES = Set.of(
            "baidu-female",
            "zh-CN-XiaoxiaoNeural", "zh-CN-YunxiNeural", "zh-CN-YunyangNeural", "zh-CN-XiaoyiNeural");
    private static final String DEFAULT_VOICE = "baidu-female";
    private static final int MAX_TEXT = 2000;
    private static final int IP_LIMIT = 240;
    private static final long IP_WINDOW_MS = 600_000;

    public record TtsRequest(@NotBlank @Size(max = MAX_TEXT) String text, @Size(max = 80) String voice) {}

    private final String serviceUrl;
    private final Path cacheDir;
    private final tools.jackson.databind.ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private record Window(int count, long since) {}

    public TtsController(@Value("${app.tts.url:http://tts:8811}") String serviceUrl,
                         @Value("${app.tts.cache-dir:/data/tts}") String cacheDir,
                         tools.jackson.databind.ObjectMapper json) {
        this.serviceUrl = serviceUrl == null || serviceUrl.isBlank() ? "http://tts:8811" : serviceUrl.replaceAll("/+$", "");
        this.cacheDir = Paths.get(cacheDir == null || cacheDir.isBlank() ? "/data/tts" : cacheDir);
        this.json = json;
    }

    @PostMapping(produces = "audio/mpeg")
    public ResponseEntity<byte[]> synthesize(@Valid @RequestBody TtsRequest input, HttpServletRequest request) {
        rateLimit(request.getRemoteAddr());
        String text = input.text().trim();
        if (text.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "朗读文本不能为空");
        String voice = input.voice() == null || input.voice().isBlank() ? DEFAULT_VOICE : input.voice().trim();
        if (!VOICES.contains(voice)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不支持的朗读声音");
        Path file = cacheDir.resolve(sha256(voice + "\n" + text) + ".mp3");
        try {
            if (Files.isRegularFile(file) && Files.size(file) > 0) return respond(Files.readAllBytes(file));
        } catch (Exception ignored) { /* 缓存损坏时重新合成 */ }
        try {
            String body = json.writeValueAsString(Map.of("text", text, "voice", voice));
            HttpRequest req = HttpRequest.newBuilder(URI.create(serviceUrl + "/synthesize"))
                    .timeout(Duration.ofSeconds(70))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<byte[]> res = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
            byte[] audio = res.body();
            if (res.statusCode() != 200 || audio == null || audio.length == 0)
                throw new IllegalStateException("tts_status_" + res.statusCode());
            try {
                Files.createDirectories(cacheDir);
                Path tmp = Files.createTempFile(cacheDir, "tts-", ".tmp");
                Files.write(tmp, audio);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception e) { log.warn("tts cache write failed ({})", e.getClass().getSimpleName()); }
            return respond(audio);
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            log.warn("tts synthesize failed ({})", e.getClass().getSimpleName());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "语音合成暂时不可用，请稍后再试");
        }
    }

    private ResponseEntity<byte[]> respond(byte[] audio) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/mpeg"))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate())
                .body(audio);
    }

    private void rateLimit(String address) {
        long now = System.currentTimeMillis();
        windows.entrySet().removeIf(e -> now - e.getValue().since() > IP_WINDOW_MS);
        Window w = windows.compute(address, (k, prev) -> prev == null ? new Window(1, now) : new Window(prev.count() + 1, prev.since()));
        if (w.count() > IP_LIMIT) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "语音请求太频繁了，休息几分钟再听");
    }

    private static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
