package dev.island.storage;

import io.minio.*;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class ImageController {
    private final MinioClient client;
    private final String bucket;
    public ImageController(@Value("${app.minio.endpoint}") String endpoint, @Value("${app.minio.username}") String user, @Value("${app.minio.password}") String password, @Value("${app.minio.bucket}") String bucket) {
        this.client = MinioClient.builder().endpoint(endpoint).credentials(user, password).build(); this.bucket = bucket;
    }
    @PostMapping("/admin/images")
    public Map<String,String> upload(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty() || file.getSize() > 5 * 1024 * 1024) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择 5 MB 以内的 PNG、JPEG 或 WebP 图片");
        try {
            byte[] bytes = file.getBytes(); String type, ext;
            if (bytes.length > 8 && bytes[0] == (byte)0x89 && bytes[1] == 0x50 && bytes[2] == 0x4e && bytes[3] == 0x47 && bytes[4] == 0x0d && bytes[5] == 0x0a && bytes[6] == 0x1a && bytes[7] == 0x0a) { type="image/png"; ext="png"; }
            else if (bytes.length > 3 && bytes[0] == (byte)0xff && bytes[1] == (byte)0xd8 && bytes[2] == (byte)0xff) { type="image/jpeg"; ext="jpg"; }
            else if (bytes.length > 12 && new String(bytes, 0, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("RIFF") && new String(bytes, 8, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("WEBP")) { type="image/webp"; ext="webp"; }
            else throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "仅支持 PNG、JPEG、WebP，不支持 SVG 或其他文件");
            try (var imageInput = javax.imageio.ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(bytes))) {
                var readers = javax.imageio.ImageIO.getImageReaders(imageInput);
                if (!readers.hasNext()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片文件无法解码");
                var reader = readers.next();
                try {
                    reader.setInput(imageInput);
                    int width = reader.getWidth(0), height = reader.getHeight(0);
                    if (width < 1 || height < 1 || width > 8000 || height > 8000 || (long)width * height > 24000000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片尺寸最多 8000 像素，且总面积不超过 2400 万像素");
                    if (reader.read(0) == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片文件无法解码");
                } finally { reader.dispose(); }
            } catch (java.io.IOException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "图片文件损坏或无法解码"); }
            synchronized (this) {
                if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
            }
            String name = UUID.randomUUID() + "." + ext;
            client.putObject(PutObjectArgs.builder().bucket(bucket).object(name).stream(new java.io.ByteArrayInputStream(bytes), bytes.length, -1).contentType(type).build());
            return Map.of("url", "/api/images/" + name);
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "图片存储暂时不可用，请稍后重试"); }
    }
    @GetMapping("/images/{name}")
    public void image(@PathVariable String name, HttpServletResponse response) {
        if (!name.matches("[a-f0-9-]{36}\\.(png|jpg|webp)")) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图片不存在");
        try {
            var info = client.statObject(StatObjectArgs.builder().bucket(bucket).object(name).build());
            response.setContentType(info.contentType()); response.setHeader("Cache-Control", "public, max-age=31536000, immutable");
            response.setHeader("X-Content-Type-Options", "nosniff");
            try (var stream = client.getObject(GetObjectArgs.builder().bucket(bucket).object(name).build())) { stream.transferTo(response.getOutputStream()); }
        } catch (Exception e) { throw new ResponseStatusException(HttpStatus.NOT_FOUND, "图片不存在或暂时不可用"); }
    }
}
