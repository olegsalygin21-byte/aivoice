package ru.aivoice;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class Config {
    public String character = "Ты игрок в Minecraft и разговариваешь голосом. Отвечай по-русски, дружелюбно, "
            + "одним коротким предложением. Не ругайся и никого не оскорбляй. "
            + "Никогда не называй настоящее имя, возраст, адрес и другие личные данные.";
    public int gpuLayers = 99;
    public int cooldownSeconds = 3;
    public boolean onlyWhenNamed = false;

    public static Config load(Path file) {
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        try {
            if (Files.exists(file)) {
                Config c = gson.fromJson(Files.readString(file), Config.class);
                if (c != null) return c;
            }
            Config c = new Config();
            Files.writeString(file, gson.toJson(c));
            return c;
        } catch (IOException | RuntimeException e) {
            AiVoiceMod.LOG.warn("Не удалось прочитать настройки", e);
            return new Config();
        }
    }
}
