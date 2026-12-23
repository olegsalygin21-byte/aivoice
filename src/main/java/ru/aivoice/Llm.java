package ru.aivoice;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;

/** Локальная нейросеть: llama-server на этом же компьютере. */
public final class Llm {
    private static final String BASE = "http://127.0.0.1:8719";
    private final HttpClient http = HttpClient.newHttpClient();
    private final Deque<JsonObject> history = new ArrayDeque<>();
    private Process process;

    public void start(Path root, int gpuLayers) throws Exception {
        if (process != null && process.isAlive()) return;
        ProcessBuilder pb = new ProcessBuilder(Downloads.server(root).toString(),
                "-m", Downloads.model(root).toString(),
                "--host", "127.0.0.1", "--port", "8719",
                "-c", "2048", "-ngl", Integer.toString(gpuLayers), "-t", "4");
        pb.redirectErrorStream(true);
        pb.redirectOutput(root.resolve("llama.log").toFile());
        process = pb.start();
        Runtime.getRuntime().addShutdownHook(new Thread(this::stop));
        for (int i = 0; i < 180; i++) {
            if (!process.isAlive()) throw new IllegalStateException("Нейросеть не запустилась, смотрите aivoice/llama.log");
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(BASE + "/health")).build();
                if (http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode() == 200) return;
            } catch (java.io.IOException ignored) {
                // ещё загружается
            }
            Thread.sleep(1000);
        }
        throw new IllegalStateException("Нейросеть загружается слишком долго");
    }

    public void stop() {
        if (process != null) process.destroy();
        process = null;
    }

    public synchronized String answer(String system, String heard) throws Exception {
        JsonArray messages = new JsonArray();
        messages.add(message("system", system));
        history.forEach(messages::add);
        messages.add(message("user", heard));

        JsonObject body = new JsonObject();
        body.add("messages", messages);
        body.addProperty("max_tokens", 80);
        body.addProperty("temperature", 0.7);

        HttpRequest req = HttpRequest.newBuilder(URI.create(BASE + "/v1/chat/completions"))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        String res = http.send(req, HttpResponse.BodyHandlers.ofString()).body();
        String text = JsonParser.parseString(res).getAsJsonObject().getAsJsonArray("choices")
                .get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString().trim();

        history.add(message("user", heard));
        history.add(message("assistant", text));
        while (history.size() > 8) history.removeFirst();
        return text;
    }

    private static JsonObject message(String role, String content) {
        JsonObject m = new JsonObject();
        m.addProperty("role", role);
        m.addProperty("content", content);
        return m;
    }
}
