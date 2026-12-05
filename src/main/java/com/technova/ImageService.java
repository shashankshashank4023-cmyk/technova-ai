package com.technova;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Image generation with swappable providers. Photorealism comes from the model, so the best results need a
 * paid provider key (Gemini or OpenAI). Without one it falls back to a free FLUX endpoint. Generated images are
 * stored in the database and served from our own origin, so they survive reloads and can be saved.
 */
@Service
public class ImageService {
    public record Generated(String id, String prompt, String provider) {}

    private record Img(byte[] data, String mime) {}

    private static final Logger log = LoggerFactory.getLogger(ImageService.class);
    private static final String ENHANCER = "You write prompts for a photorealistic image model. Rewrite the user's idea as ONE English prompt "
            + "under 70 words: subject, setting, lighting, camera and lens (for example 35mm, f/1.8), textures, mood. Do not ask for text "
            + "inside the image. If the idea asks for sexual content, graphic violence, hateful imagery, or depicts a real identifiable "
            + "person, output exactly REFUSED. Output only the prompt.";
    private static final Map<String, String> STYLES = Map.of(
            "realistic", "ultra-realistic photograph, natural lighting, shallow depth of field, fine material texture, sharp focus, 8k detail",
            "cinematic", "cinematic film still, dramatic lighting, anamorphic lens, graded colour, film grain",
            "illustration", "detailed digital illustration, clean lines, rich colours",
            "3d", "3D render, soft studio lighting, high detail",
            "anime", "anime style, vibrant colours, clean line art",
            "sketch", "pencil sketch, monochrome, hand drawn",
            "logo", "minimal flat vector logo, white background");
    private static final Map<String, int[]> FLUX_SIZES = Map.of("square", new int[]{1024, 1024}, "portrait", new int[]{768, 1024}, "wide", new int[]{1024, 576});
    private static final Map<String, String> OPENAI_SIZES = Map.of("square", "1024x1024", "portrait", "1024x1536", "wide", "1536x1024");

    private final ClaudeService claude;
    private final Http http;
    private final StoredImageRepo repo;
    private final ObjectMapper mapper = new ObjectMapper();
    private final String provider, openaiKey, geminiKey, geminiModel, fluxBase, azureEndpoint, azureKey, azureDeployment, azureVersion;

    public ImageService(ClaudeService claude, Http http, StoredImageRepo repo,
                        @Value("${image.provider}") String provider, @Value("${openai.api-key}") String openaiKey,
                        @Value("${gemini.api-key}") String geminiKey, @Value("${gemini.image-model}") String geminiModel,
                        @Value("${image.base-url}") String fluxBase,
                        @Value("${azure.openai.endpoint}") String azureEndpoint, @Value("${azure.openai.key}") String azureKey,
                        @Value("${azure.openai.image-deployment}") String azureDeployment, @Value("${azure.openai.api-version}") String azureVersion) {
        this.claude = claude; this.http = http; this.repo = repo; this.provider = provider;
        this.openaiKey = openaiKey; this.geminiKey = geminiKey; this.geminiModel = geminiModel; this.fluxBase = fluxBase;
        this.azureEndpoint = azureEndpoint; this.azureKey = azureKey; this.azureDeployment = azureDeployment; this.azureVersion = azureVersion;
    }

    public String activeProvider() {
        if (!"auto".equals(provider)) return provider;
        if (!azureEndpoint.isBlank() && !azureKey.isBlank()) return "azure";
        if (!geminiKey.isBlank()) return "gemini";
        if (!openaiKey.isBlank()) return "openai";
        return "flux";
    }

    public Generated generate(String idea, String style, String ratio) throws Exception {
        String prompt = idea;
        if (claude.configured()) {
            String p = claude.complete(ENHANCER, List.of(new ClaudeService.Msg("user", idea)), 220).trim();
            if (p.startsWith("REFUSED")) throw new IllegalArgumentException("I cannot create that image. Try a different idea.");
            if (!p.isBlank()) prompt = p;
        }
        prompt = prompt + ", " + STYLES.getOrDefault(style == null ? "" : style, STYLES.get("realistic"));
        String used = activeProvider();
        Img img;
        try {
            img = switch (used) {
                case "azure" -> azure(prompt, ratio);
                case "gemini" -> gemini(prompt);
                case "openai" -> openai(prompt, ratio);
                default -> flux(prompt, ratio);
            };
        } catch (Exception e) {
            if ("flux".equals(used)) throw e;
            log.warn("Image provider {} failed ({}); falling back to flux", used, e.toString());
            used = "flux";
            img = flux(prompt, ratio);
        }
        if (img.data().length > 9_000_000) throw new IllegalStateException("Generated image is too large.");
        StoredImage s = new StoredImage();
        s.id = UUID.randomUUID().toString();
        s.prompt = prompt.length() > 1200 ? prompt.substring(0, 1200) : prompt;
        s.mime = img.mime();
        s.provider = used;
        s.data = img.data();
        repo.save(s);
        return new Generated(s.id, prompt, used);
    }

    private Img flux(String prompt, String ratio) throws Exception {
        int[] sz = FLUX_SIZES.getOrDefault(ratio == null ? "" : ratio, FLUX_SIZES.get("square"));
        String url = fluxBase + URLEncoder.encode(prompt, StandardCharsets.UTF_8).replace("+", "%20")
                + "?width=" + sz[0] + "&height=" + sz[1] + "&nologo=true&safe=true&model=flux&seed=" + ThreadLocalRandom.current().nextInt(1, 1_000_000);
        HttpResponse<byte[]> r = http.get(url, 70);
        String type = r.headers().firstValue("content-type").orElse("");
        if (r.statusCode() / 100 != 2 || !type.startsWith("image/")) throw new IllegalStateException("Image service returned " + r.statusCode());
        return new Img(r.body(), type.split(";")[0]);
    }

    private Img azure(String prompt, String ratio) throws Exception {
        boolean dalle = azureDeployment.toLowerCase(Locale.ROOT).contains("dall");
        String key = ratio == null ? "square" : ratio;
        String size = dalle ? Map.of("square", "1024x1024", "portrait", "1024x1792", "wide", "1792x1024").getOrDefault(key, "1024x1024")
                : OPENAI_SIZES.getOrDefault(key, "1024x1024");
        ObjectNode b = mapper.createObjectNode();
        b.put("prompt", prompt);
        b.put("n", 1);
        b.put("size", size);
        String url = azureEndpoint.replaceAll("/+$", "") + "/openai/deployments/" + azureDeployment + "/images/generations?api-version=" + azureVersion;
        HttpResponse<byte[]> r = http.postJson(url, mapper.writeValueAsString(b), 120, "api-key", azureKey);
        if (r.statusCode() / 100 != 2) throw new IllegalStateException("Azure OpenAI image error " + r.statusCode());
        JsonNode d = mapper.readTree(r.body()).path("data").path(0);
        String b64 = d.path("b64_json").asText("");
        if (!b64.isBlank()) return new Img(Base64.getDecoder().decode(b64), "image/png");
        String link = d.path("url").asText("");
        if (link.startsWith("https://")) return new Img(http.bytes(link, 60), "image/png");
        throw new IllegalStateException("Azure OpenAI returned no image");
    }

    private Img openai(String prompt, String ratio) throws Exception {
        ObjectNode b = mapper.createObjectNode();
        b.put("model", "gpt-image-1");
        b.put("prompt", prompt);
        b.put("n", 1);
        b.put("size", OPENAI_SIZES.getOrDefault(ratio == null ? "" : ratio, "1024x1024"));
        b.put("quality", "medium");
        HttpResponse<byte[]> r = http.postJson("https://api.openai.com/v1/images/generations", mapper.writeValueAsString(b), 120,
                "Authorization", "Bearer " + openaiKey);
        if (r.statusCode() / 100 != 2) throw new IllegalStateException("OpenAI image error " + r.statusCode());
        String b64 = mapper.readTree(r.body()).path("data").path(0).path("b64_json").asText("");
        if (b64.isBlank()) throw new IllegalStateException("OpenAI returned no image");
        return new Img(Base64.getDecoder().decode(b64), "image/png");
    }

    private Img gemini(String prompt) throws Exception {
        ObjectNode b = mapper.createObjectNode();
        b.putArray("contents").addObject().putArray("parts").addObject().put("text", prompt);
        HttpResponse<byte[]> r = http.postJson("https://generativelanguage.googleapis.com/v1beta/models/" + geminiModel + ":generateContent",
                mapper.writeValueAsString(b), 120, "x-goog-api-key", geminiKey);
        if (r.statusCode() / 100 != 2) throw new IllegalStateException("Gemini image error " + r.statusCode());
        for (JsonNode part : mapper.readTree(r.body()).path("candidates").path(0).path("content").path("parts")) {
            JsonNode inline = part.has("inlineData") ? part.path("inlineData") : part.path("inline_data");
            String data = inline.path("data").asText("");
            if (!data.isBlank()) {
                String mime = inline.path("mimeType").asText(inline.path("mime_type").asText("image/png"));
                return new Img(Base64.getDecoder().decode(data), mime);
            }
        }
        throw new IllegalStateException("Gemini returned no image");
    }

    /** Vector fallback drawn by Claude as SVG (sanitised). */
    public String svg(String idea, String style) throws Exception {
        String raw = claude.complete(
                "You are an SVG illustrator. Output ONE complete <svg> element with a viewBox of 0 0 800 800, using only shapes, paths, gradients and text. "
                        + "No scripts, no external links, no <image>. Make it colourful and well composed. Output only the SVG code. "
                        + "Refuse sexual, graphic violent or real-person content by outputting exactly REFUSED.",
                List.of(new ClaudeService.Msg("user", idea + (style == null || style.isBlank() ? "" : " (style: " + style + ")"))), 3500);
        int a = raw.indexOf("<svg"), b = raw.lastIndexOf("</svg>");
        if (a < 0 || b < 0) throw new IllegalArgumentException("I could not draw that. Try a different idea.");
        return raw.substring(a, b + 6)
                .replaceAll("(?is)<script.*?</script>", "")
                .replaceAll("(?is)<foreignObject.*?</foreignObject>", "")
                .replaceAll("(?i)\\son\\w+\\s*=\\s*(\"[^\"]*\"|'[^']*')", "")
                .replaceAll("(?i)(xlink:)?href\\s*=\\s*(\"https?:[^\"]*\"|'https?:[^']*')", "");
    }

    public StoredImage find(String id) { return repo.findById(id).orElse(null); }

    public long count() { return repo.count(); }
}
