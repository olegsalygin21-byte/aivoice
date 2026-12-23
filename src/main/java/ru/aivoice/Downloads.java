package ru.aivoice;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Скачивает всё нужное один раз, при первом включении. */
public final class Downloads {
    private static final String VOSK = "https://alphacephei.com/vosk/models/vosk-model-small-ru-0.22.zip";
    private static final String MODEL = "https://huggingface.co/bartowski/Qwen2.5-3B-Instruct-GGUF/resolve/main/Qwen2.5-3B-Instruct-Q4_K_M.gguf";
    private static final String LLAMA_API = "https://api.github.com/repos/ggml-org/llama.cpp/releases?per_page=10";

    private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();

    public static Path voskDir(Path root) { return root.resolve("vosk-model-small-ru-0.22"); }
    public static Path model(Path root) { return root.resolve("model.gguf"); }
    public static Path server(Path root) { return root.resolve("llama").resolve("llama-server.exe"); }

    public static void all(Path root) throws Exception {
        Files.createDirectories(root);
        if (!Files.isDirectory(voskDir(root))) {
            AiVoiceMod.say("Скачиваю распознавание речи (около 45 МБ)...");
            Path zip = root.resolve("vosk.zip");
            download(VOSK, zip);
            unzip(zip, root);
        }
        if (!Files.exists(server(root))) {
            AiVoiceMod.say("Скачиваю движок нейросети...");
            Path zip = root.resolve("llama.zip");
            download(llamaUrl(), zip);
            unzip(zip, root.resolve("llama"));
        }
        if (!Files.exists(model(root))) {
            AiVoiceMod.say("Скачиваю модель (около 2 ГБ), это долго. Не закрывайте игру.");
            download(MODEL, model(root));
        }
    }

    private static String llamaUrl() throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create(LLAMA_API)).header("User-Agent", "aivoice").build();
        String body = HTTP.send(req, HttpResponse.BodyHandlers.ofString()).body();
        for (JsonElement release : JsonParser.parseString(body).getAsJsonArray()) {
            for (JsonElement a : release.getAsJsonObject().getAsJsonArray("assets")) {
                JsonObject asset = a.getAsJsonObject();
                String name = asset.get("name").getAsString();
                if (name.startsWith("llama-") && name.endsWith("win-vulkan-x64.zip")) {
                    return asset.get("browser_download_url").getAsString();
                }
            }
        }
        throw new IOException("Не нашёл сборку llama.cpp для Windows");
    }

    private static void download(String url, Path target) throws Exception {
        Path part = target.resolveSibling(target.getFileName() + ".part");
        HttpRequest req = HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "aivoice").build();
        HttpResponse<Path> res = HTTP.send(req, HttpResponse.BodyHandlers.ofFile(part));
        if (res.statusCode() != 200) throw new IOException("Ошибка скачивания " + res.statusCode() + ": " + url);
        Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private static void unzip(Path zip, Path dir) throws IOException {
        Path base = dir.toAbsolutePath().normalize();
        try (InputStream in = Files.newInputStream(zip); ZipInputStream z = new ZipInputStream(in)) {
            for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                Path out = base.resolve(e.getName()).normalize();
                if (!out.startsWith(base)) throw new IOException("Плохой архив");
                if (e.isDirectory()) {
                    Files.createDirectories(out);
                } else {
                    Files.createDirectories(out.getParent());
                    Files.copy(z, out, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        Files.delete(zip);
    }
}
