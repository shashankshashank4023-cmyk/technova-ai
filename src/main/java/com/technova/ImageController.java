package com.technova;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api")
public class ImageController {
    public record ImageRequest(String prompt, String style, String ratio, String mode) {}

    private static final Pattern UUID_RE = Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");
    private static final Set<String> MIMES = Set.of("image/png", "image/jpeg", "image/webp");

    private final ImageService images;

    public ImageController(ImageService images) { this.images = images; }

    @PostMapping("/image")
    public ResponseEntity<?> image(@RequestBody ImageRequest req) {
        String idea = req.prompt() == null ? "" : req.prompt().trim();
        if (idea.isEmpty() || idea.length() > 300) return ChatController.err(HttpStatus.BAD_REQUEST, "Describe the image (max 300 characters).");
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            if ("svg".equals(req.mode())) {
                out.put("type", "svg");
                out.put("svg", images.svg(idea, req.style()));
                out.put("prompt", idea);
            } else {
                ImageService.Generated g = images.generate(idea, req.style(), req.ratio());
                out.put("type", "photo");
                out.put("url", "/api/images/" + g.id());
                out.put("prompt", g.prompt());
                out.put("provider", g.provider());
            }
            return ResponseEntity.ok(out);
        } catch (IllegalArgumentException e) {
            return ChatController.err(HttpStatus.UNPROCESSABLE_ENTITY, e.getMessage());
        } catch (IllegalStateException e) {
            return ChatController.err(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        } catch (Exception e) {
            return ChatController.err(HttpStatus.BAD_GATEWAY, "The image service is busy. Please try again.");
        }
    }

    @GetMapping("/images/{id}")
    public ResponseEntity<byte[]> get(@PathVariable String id) {
        if (!UUID_RE.matcher(id).matches()) return ResponseEntity.notFound().build();
        StoredImage s = images.find(id);
        if (s == null) return ResponseEntity.notFound().build();
        String mime = MIMES.contains(s.mime) ? s.mime : "image/png";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(mime))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .header("X-Content-Type-Options", "nosniff")
                .body(s.data);
    }
}
