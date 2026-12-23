package ru.aivoice;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

/** Озвучка голосом Windows. Текст передаётся только через файл, в команду он не попадает. */
public final class Tts {
    private static final String SCRIPT = """
            $ErrorActionPreference = 'Stop'
            Add-Type -AssemblyName System.Speech
            $s = New-Object System.Speech.Synthesis.SpeechSynthesizer
            $v = $s.GetInstalledVoices() | Where-Object { $_.VoiceInfo.Culture.Name -eq 'ru-RU' } | Select-Object -First 1
            if ($v) { $s.SelectVoice($v.VoiceInfo.Name) }
            $f = New-Object System.Speech.AudioFormat.SpeechAudioFormatInfo(48000, [System.Speech.AudioFormat.AudioBitsPerSample]::Sixteen, [System.Speech.AudioFormat.AudioChannel]::Mono)
            $s.SetOutputToWaveFile((Join-Path $env:AIVOICE_DIR 'speech.wav'), $f)
            $s.Speak([IO.File]::ReadAllText((Join-Path $env:AIVOICE_DIR 'speech.txt'), [Text.Encoding]::UTF8))
            $s.Dispose()
            """;

    /** Возвращает звук 48 кГц, моно, 16 бит. */
    public static short[] speak(Path dir, String text) throws Exception {
        Files.writeString(dir.resolve("speech.txt"), text);
        String encoded = Base64.getEncoder().encodeToString(SCRIPT.getBytes(StandardCharsets.UTF_16LE));
        ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded);
        pb.environment().put("AIVOICE_DIR", dir.toAbsolutePath().toString());
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        pb.redirectError(dir.resolve("tts.log").toFile());
        Process p = pb.start();
        if (!p.waitFor(20, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IOException("Озвучка зависла");
        }
        if (p.exitValue() != 0) throw new IOException("Ошибка озвучки, смотрите aivoice/tts.log");
        return pcm(Files.readAllBytes(dir.resolve("speech.wav")));
    }

    static short[] pcm(byte[] wav) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
        int pos = 12;
        while (pos + 8 <= wav.length) {
            String id = new String(wav, pos, 4, StandardCharsets.US_ASCII);
            int size = b.getInt(pos + 4);
            if (id.equals("data")) {
                short[] out = new short[Math.min(size, wav.length - pos - 8) / 2];
                for (int i = 0; i < out.length; i++) out[i] = b.getShort(pos + 8 + i * 2);
                return out;
            }
            pos += 8 + size + (size & 1);
        }
        throw new IOException("Пустой звуковой файл");
    }
}
