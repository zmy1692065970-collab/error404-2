package com.campus.desk.tickets;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class DeskModel {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final ObjectMapper json;
    private final String model;

    DeskModel(ObjectMapper json, @Value("${campus.assist.model:qwen2.5:7b-instruct-q4_K_M}") String model) {
        this.json = json;
        this.model = model;
    }

    JsonNode generate(String instruction, Object data) {
        if (model.isBlank() || model.contains("cloud")) return null;
        try {
            var messages = List.of(Map.of("role", "system", "content", instruction),
                    Map.of("role", "user", "content", json.writeValueAsString(data)));
            var payload = Map.of("model", model, "messages", messages, "stream", false,
                    "format", "json", "options", Map.of("temperature", 0.1, "num_predict", 480));
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:11434/api/chat"))
                    .timeout(Duration.ofSeconds(45)).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return null;
            return json.readTree(json.readTree(response.body()).at("/message/content").asText());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException unavailable) {
            // 本地模型不可用或返回格式异常时使用可核对的资料原文。
        }
        return null;
    }
}
