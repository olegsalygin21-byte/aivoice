package ru.aivoice;

import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.vosk.Model;
import org.vosk.Recognizer;
import su.plo.voice.api.client.PlasmoVoiceClient;

public final class AiVoiceMod implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("aivoice");
    static volatile boolean enabled;

    private final Ears ears = new Ears();
    private final VoiceAddon addon = new VoiceAddon(ears);
    private final Llm llm = new Llm();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "aivoice");
        t.setDaemon(true);
        return t;
    });
    private final AtomicBoolean busy = new AtomicBoolean();
    private final Path root = FabricLoader.getInstance().getGameDir().resolve("aivoice");
    private volatile Config config = new Config();
    private volatile String surroundings = "";
    private volatile String myName = "";
    private volatile Model speechModel;
    private long quietUntil;

    @Override
    public void onInitializeClient() {
        PlasmoVoiceClient.getAddonsLoader().load(addon);
        KeyMapping key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.aivoice.toggle",
                InputConstants.Type.KEYBOARD, InputConstants.KEY_K, KeyMapping.Category.MISC));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (key.consumeClick()) toggle();
            if (!enabled || client.player == null || client.level == null) return;
            look(client);
            for (Ears.Phrase phrase : ears.finished()) {
                // пока отвечаем, новые фразы пропускаем
                if (System.currentTimeMillis() > quietUntil && busy.compareAndSet(false, true)) {
                    worker.execute(() -> reply(phrase));
                }
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> llm.stop());
    }

    private void toggle() {
        enabled = !enabled;
        ears.clear();
        if (!enabled) {
            say("ИИ выключен");
            return;
        }
        say("ИИ включается...");
        worker.execute(() -> {
            try {
                java.nio.file.Files.createDirectories(root);
                config = Config.load(root.resolve("settings.json"));
                Downloads.all(root);
                if (speechModel == null) speechModel = new Model(Downloads.voskDir(root).toAbsolutePath().toString());
                llm.start(root, config.gpuLayers);
                say("ИИ готов и слушает");
            } catch (Throwable e) {
                enabled = false;
                LOG.error("Ошибка запуска", e);
                say("Ошибка запуска: " + e.getMessage());
            }
        });
    }

    private void reply(Ears.Phrase phrase) {
        try {
            if (!enabled || speechModel == null) return;
            String text;
            try (Recognizer recognizer = new Recognizer(speechModel, 16000f)) {
                recognizer.acceptWaveForm(phrase.samples16k(), phrase.samples16k().length);
                text = com.google.gson.JsonParser.parseString(recognizer.getFinalResult())
                        .getAsJsonObject().get("text").getAsString();
            }
            if (text.isBlank()) return;
            if (config.onlyWhenNamed && !text.toLowerCase().contains(myName.toLowerCase())) return;

            String system = config.character + " Твой ник: " + myName + ". " + surroundings;
            String answer = llm.answer(system, phrase.nick() + " говорит: " + text);
            if (answer.isBlank() || !enabled) return;
            say(phrase.nick() + ": " + text);
            say("ИИ: " + answer);
            addon.say(Tts.speak(root, answer));
            quietUntil = System.currentTimeMillis() + config.cooldownSeconds * 1000L;
        } catch (Exception e) {
            LOG.error("Ошибка ответа", e);
            say("Ошибка: " + e.getMessage());
        } finally {
            busy.set(false);
        }
    }

    /** Что вокруг. Координаты не передаём, чтобы ИИ не выдал их вслух. */
    private void look(Minecraft client) {
        Player me = client.player;
        myName = me.getName().getString();
        Set<String> players = new LinkedHashSet<>();
        Set<String> monsters = new LinkedHashSet<>();
        for (Entity e : client.level.entitiesForRendering()) {
            if (e == me || e.distanceTo(me) > 24) continue;
            if (e instanceof Player) players.add(e.getName().getString());
            else if (e instanceof Enemy) monsters.add(e.getName().getString());
        }
        surroundings = "Здоровье: " + (int) me.getHealth() + " из " + (int) me.getMaxHealth()
                + ". Игроки рядом: " + (players.isEmpty() ? "нет" : String.join(", ", players))
                + ". Монстры рядом: " + (monsters.isEmpty() ? "нет" : String.join(", ", monsters)) + ".";
    }

    /** Сообщение в чат, видно только вам. */
    static void say(String message) {
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> client.gui.hud.getChat().addClientSystemMessage(Component.literal("[AI] " + message)));
    }
}
