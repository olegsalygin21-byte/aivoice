package ru.aivoice;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import su.plo.voice.api.addon.AddonInitializer;
import su.plo.voice.api.addon.InjectPlasmoVoice;
import su.plo.voice.api.addon.annotation.Addon;
import su.plo.voice.api.audio.codec.AudioEncoder;
import su.plo.voice.api.client.PlasmoVoiceClient;
import su.plo.voice.api.client.audio.capture.ClientActivation;
import su.plo.voice.api.client.event.audio.source.AudioSourceWriteEvent;
import su.plo.voice.api.event.EventSubscribe;
import su.plo.voice.proto.data.audio.capture.VoiceActivation;
import su.plo.voice.proto.data.audio.source.PlayerSourceInfo;
import su.plo.voice.proto.packets.tcp.serverbound.PlayerAudioEndPacket;
import su.plo.voice.proto.packets.udp.serverbound.PlayerAudioPacket;

@Addon(id = "pv-addon-aivoice", name = "AI Voice", version = "1.0.0", authors = {"aivoice"})
public final class VoiceAddon implements AddonInitializer {
    @InjectPlasmoVoice
    private PlasmoVoiceClient voice;

    // Большое начальное число: получатели не путают пакеты бота с пакетами микрофона.
    private final AtomicLong sequence = new AtomicLong(1_000_000_000L);
    private final Ears ears;

    public VoiceAddon(Ears ears) {
        this.ears = ears;
    }

    @Override
    public void onAddonInitialize() {
        AiVoiceMod.LOG.info("Подключён к Plasmo Voice");
    }

    @EventSubscribe
    public void onVoice(AudioSourceWriteEvent event) {
        if (!AiVoiceMod.enabled) return;
        if (event.getSource().getSourceInfo() instanceof PlayerSourceInfo info) {
            ears.add(info.getPlayerInfo().getPlayerId(), info.getPlayerInfo().getPlayerNick(), event.getSamples());
        }
    }

    public void say(short[] samples) throws Exception {
        var server = voice.getServerInfo().orElseThrow(() -> new IllegalStateException("Нет голосового чата на сервере"));
        var udp = voice.getUdpClientManager().getClient()
                .orElseThrow(() -> new IllegalStateException("Голосовой чат не подключён"));
        if (voice.getAudioCapture().isServerMuted()) return;

        int frame = server.getVoiceInfo().getFrameSize();
        short distance = (short) voice.getActivationManager().getParentActivation()
                .map(ClientActivation::getDistance).orElse(16).intValue();
        var encryption = server.getEncryption();
        AudioEncoder encoder = server.createOpusEncoder(false);
        try {
            long next = System.nanoTime();
            for (int i = 0; i < samples.length && AiVoiceMod.enabled; i += frame) {
                byte[] data = encoder.encode(Arrays.copyOfRange(samples, i, i + frame));
                if (encryption.isPresent()) data = encryption.get().encrypt(data);
                udp.sendPacket(new PlayerAudioPacket(sequence.incrementAndGet(), data,
                        VoiceActivation.PROXIMITY_ID, distance, false));
                next += frame * 1_000_000_000L / 48000;
                long sleep = (next - System.nanoTime()) / 1_000_000;
                if (sleep > 0) Thread.sleep(sleep);
            }
        } finally {
            encoder.close();
            voice.getServerConnection().ifPresent(c -> c.sendPacket(new PlayerAudioEndPacket(
                    sequence.incrementAndGet(), VoiceActivation.PROXIMITY_ID, distance)));
        }
    }
}
