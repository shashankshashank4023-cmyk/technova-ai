package com.technova;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Small shared HTTP helper with sane timeouts, used by the live-data pipeline and image providers. */
@Component
public class Http {
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private final ObjectMapper mapper = new ObjectMapper();

    public HttpResponse<byte[]> get(String url, int timeoutSeconds) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(timeoutSeconds))
                .header("User-Agent", "TechNovaAI/2.0").GET().build();
        return client.send(req, HttpResponse.BodyHandlers.ofByteArray());
    }

    public byte[] bytes(String url, int timeoutSeconds) throws IOException, InterruptedException {
        HttpResponse<byte[]> r = get(url, timeoutSeconds);
        if (r.statusCode() / 100 != 2) throw new IOException("HTTP " + r.statusCode() + " from " + URI.create(url).getHost());
        return r.body();
    }

    public JsonNode json(String url) throws IOException, InterruptedException {
        return mapper.readTree(bytes(url, 10));
    }

    public HttpResponse<byte[]> postJson(String url, String body, int timeoutSeconds, String... headers) throws IOException, InterruptedException {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(timeoutSeconds))
                .header("content-type", "application/json");
        for (int i = 0; i + 1 < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        return client.send(b.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofByteArray());
    }
}
