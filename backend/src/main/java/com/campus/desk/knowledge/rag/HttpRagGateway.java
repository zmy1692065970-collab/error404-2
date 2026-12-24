package com.campus.desk.knowledge.rag;

import com.campus.desk.knowledge.KnowledgeVersion;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 通过本机 HTTP 调用 rag/ 侧车；所有失败都转成 RagUnavailableException，由上层降级。 */
@Component
public class HttpRagGateway implements RagGateway {
    private static final Logger log = LoggerFactory.getLogger(HttpRagGateway.class);

    private final HttpClient http;
    private final ObjectMapper json;
    private final String baseUrl;
    private final boolean enabled;
    private final int topK;
    private final Duration searchTimeout;
    private final Duration answerTimeout;
    private final Duration ingestTimeout;

    public HttpRagGateway(
            ObjectMapper json,
            @Value("${campus.rag.base-url:http://127.0.0.1:8011}") String baseUrl,
            @Value("${campus.rag.enabled:true}") boolean enabled,
            @Value("${campus.rag.top-k:8}") int topK,
            @Value("${campus.rag.timeout.connect-ms:2000}") int connectMs,
            @Value("${campus.rag.timeout.search-ms:8000}") int searchMs,
            @Value("${campus.rag.timeout.answer-ms:45000}") int answerMs,
            @Value("${campus.rag.timeout.ingest-ms:60000}") int ingestMs) {
        this.json = json;
        this.baseUrl = baseUrl;
        this.enabled = enabled;
        this.topK = topK;
        this.searchTimeout = Duration.ofMillis(searchMs);
        this.answerTimeout = Duration.ofMillis(answerMs);
        this.ingestTimeout = Duration.ofMillis(ingestMs);
        this.http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(connectMs))
            // uvicorn 只支持 HTTP/1.1；HTTP/2 明文升级会让请求体丢失（表现为 422 body required）
            .version(HttpClient.Version.HTTP_1_1)
            .build();
    }

    @Override
    public boolean enabled() {
        return enabled;
    }

    @Override
    public boolean healthy() {
        if (!enabled) {
            return false;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/health"))
                .timeout(Duration.ofSeconds(2)).GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return response.statusCode() == 200 && json.readTree(response.body()).path("ok").asBoolean(false);
        } catch (IOException | InterruptedException | RuntimeException e) {
            reinterrupt(e);
            return false;
        }
    }

    @Override
    public List<Hit> search(String query) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("query", query);
        payload.put("topK", topK);
        JsonNode body = post("/search", payload, searchTimeout);
        List<Hit> hits = new ArrayList<>();
        for (JsonNode node : body.path("hits")) {
            hits.add(new Hit(
                node.path("versionId").asText(),
                node.path("chunkNo").asInt(),
                node.path("title").asText(""),
                node.path("text").asText(),
                node.path("score").asDouble()));
        }
        return hits;
    }

    @Override
    public Answer answer(String question, List<Context> contexts) {
        return answer(question, contexts, null);
    }

    @Override
    public Answer answer(String question, List<Context> contexts, String profile) {
        JsonNode body = post("/answer", answerPayload(question, contexts, profile), answerTimeout);
        return toAnswer(body);
    }

    @Override
    public boolean judge(String question, List<Context> contexts, String profile) {
        JsonNode body = post("/judge", answerPayload(question, contexts, profile), answerTimeout);
        return body.path("sufficient").asBoolean(false);
    }

    @Override
    public Answer answerStream(String question, List<Context> contexts, Consumer<String> onToken) {
        return answerStream(question, contexts, null, onToken);
    }

    @Override
    public Answer answerStream(String question, List<Context> contexts, String profile, Consumer<String> onToken) {
        if (!enabled) {
            throw new RagUnavailableException("RAG 未启用");
        }
        try {
            String body = json.writeValueAsString(answerPayload(question, contexts, profile));
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/answer/stream"))
                .timeout(answerTimeout)
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
            HttpResponse<Stream<String>> response = http.send(request, HttpResponse.BodyHandlers.ofLines());
            if (response.statusCode() >= 400) {
                String error;
                try (Stream<String> lines = response.body()) {
                    error = lines.collect(java.util.stream.Collectors.joining("\n"));
                }
                throw new RagUnavailableException("/answer/stream 返回 HTTP " + response.statusCode() + ": " + error);
            }
            JsonNode done = null;
            try (Stream<String> lines = response.body()) {
                for (String line : (Iterable<String>) lines::iterator) {
                    if (line == null || !line.startsWith("data:")) {
                        continue;
                    }
                    String data = line.substring(5).strip();
                    if (data.isEmpty()) {
                        continue;
                    }
                    JsonNode event = json.readTree(data);
                    String type = event.path("type").asText();
                    if ("token".equals(type)) {
                        String text = event.path("text").asText("");
                        if (!text.isEmpty() && onToken != null) {
                            onToken.accept(text);
                        }
                    } else if ("done".equals(type)) {
                        done = event;
                    }
                }
            }
            if (done == null) {
                throw new RagUnavailableException("/answer/stream 未收到完成事件");
            }
            return toAnswer(done);
        } catch (IOException | InterruptedException e) {
            reinterrupt(e);
            throw new RagUnavailableException("/answer/stream 调用失败: " + e.getMessage(), e);
        }
    }

    private static Map<String, Object> answerPayload(String question, List<Context> contexts, String profile) {
        List<Map<String, Object>> payloadContexts = new ArrayList<>();
        for (Context context : contexts) {
            payloadContexts.add(Map.of(
                "versionId", context.versionId(),
                "title", context.title() == null ? "" : context.title(),
                "text", context.text()));
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("question", question);
        payload.put("contexts", payloadContexts);
        if (profile != null && !profile.isBlank()) {
            payload.put("profile", profile);
        }
        return payload;
    }

    private Answer toAnswer(JsonNode body) {
        List<Integer> cited = new ArrayList<>();
        for (JsonNode node : body.path("cited")) {
            cited.add(node.asInt());
        }
        return new Answer(
            body.path("answer").asText(""),
            cited,
            body.path("mode").asText("rag"),
            body.path("latencyMs").asLong(0));
    }

    @Override
    public IngestResult ingest(KnowledgeVersion version) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("versionId", version.id());
        payload.put("itemId", version.itemId());
        payload.put("title", version.title());
        payload.put("category", version.category());
        payload.put("body", version.body());
        payload.put("applicability", version.applicability());
        payload.put("source", version.sourceTitle());
        payload.put("validFrom", version.validFrom() == null ? null : version.validFrom().toString());
        payload.put("validTo", version.validTo() == null ? null : version.validTo().toString());
        JsonNode body = post("/ingest", payload, ingestTimeout);
        return new IngestResult(body.path("chunks").asInt(0), body.path("skipped").asBoolean(false));
    }

    @Override
    public void delete(String versionId) {
        post("/delete", Map.of("versionId", versionId), searchTimeout);
    }

    private JsonNode post(String path, Object payload, Duration timeout) {
        if (!enabled) {
            throw new RagUnavailableException("RAG 未启用");
        }
        try {
            String body = json.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(timeout)
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 400) {
                throw new RagUnavailableException(path + " 返回 HTTP " + response.statusCode() + ": " + response.body());
            }
            return json.readTree(response.body());
        } catch (IOException | InterruptedException e) {
            reinterrupt(e);
            throw new RagUnavailableException(path + " 调用失败: " + e.getMessage(), e);
        }
    }

    private static void reinterrupt(Exception e) {
        if (e instanceof InterruptedException) {
            Thread.currentThread().interrupt();
        }
    }
}
