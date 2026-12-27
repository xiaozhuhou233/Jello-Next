package io.github.sst.remake.record;

import io.github.sst.remake.Client;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.AudioStream;
import net.minecraft.client.sound.SoundListenerTransform;
import net.minecraft.client.sound.Source;
import net.minecraft.client.sound.StaticSound;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.Vec3d;

import javax.sound.sampled.AudioFormat;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Pure-Java, in-process Minecraft Game-Audio-Only capture mixer (48 kHz, 16-bit Stereo PCM WAV).
 *
 * Captures ONLY sounds played through Minecraft's own OpenAL SoundEngine (StaticSound & AudioStream):
 * - 100% excludes microphone input.
 * - 100% excludes all other desktop/system applications (music players, browsers, Discord, OS alerts).
 * - Preserves 3D stereo panning, distance attenuation, pitch shifting, looping, and master volume.
 * - Zero overhead when not recording.
 */
public final class GameAudioCapture {
    public static final GameAudioCapture INSTANCE = new GameAudioCapture();

    public static final int SAMPLE_RATE = 48_000;
    public static final int CHANNELS = 2;

    private static final class PcmClip {
        final short[] samples; // interleaved (channels == 1 or 2)
        final int sampleRate;
        final int channels;
        final int frameCount;

        PcmClip(short[] samples, int sampleRate, int channels) {
            this.samples = samples;
            this.sampleRate = Math.max(8000, sampleRate);
            this.channels = Math.max(1, Math.min(2, channels));
            this.frameCount = samples.length / this.channels;
        }
    }

    private static final class StreamChunk {
        final short[] samples;
        final int channels;
        final int sampleRate;
        int frameOffset = 0;

        StreamChunk(short[] samples, int sampleRate, int channels) {
            this.samples = samples;
            this.sampleRate = Math.max(8000, sampleRate);
            this.channels = Math.max(1, Math.min(2, channels));
        }

        int totalFrames() {
            return samples.length / channels;
        }
    }

    private static final class VoiceState {
        volatile PcmClip clip;
        final ConcurrentLinkedQueue<StreamChunk> streamQueue = new ConcurrentLinkedQueue<>();
        volatile boolean streaming = false;
        volatile boolean playing = false;
        volatile boolean paused = false;
        volatile boolean looping = false;
        volatile boolean relative = false;
        volatile boolean attenuate = true;
        volatile float attenuation = 16.0F;
        volatile float volume = 1.0F;
        volatile float pitch = 1.0F;
        volatile Vec3d pos = Vec3d.ZERO;
        double samplePos = 0.0;
        double streamFrac = 0.0;
    }

    private final Map<StaticSound, PcmClip> clipCache = Collections.synchronizedMap(new WeakHashMap<>());
    private final ConcurrentHashMap<Source, VoiceState> voices = new ConcurrentHashMap<>();

    private volatile Vec3d listenerPos = Vec3d.ZERO;
    private volatile Vec3d listenerRight = new Vec3d(1.0, 0.0, 0.0);

    private final AtomicBoolean active = new AtomicBoolean(false);
    private volatile File activeWavFile;
    private volatile long startNs;
    private volatile long totalStereoFramesWritten;
    private volatile long nonZeroSampleCount;
    private Thread mixerThread;

    private GameAudioCapture() {}

    // -------------------------------------------------------------------------
    // Mixin Hooks (Minecraft SoundEngine ONLY — zero mic, zero desktop audio)
    // -------------------------------------------------------------------------
    public void onStaticSoundCreated(StaticSound sound, ByteBuffer sample, AudioFormat format) {
        if (sound == null || sample == null || format == null) return;
        try {
            short[] pcm = decodeToPcm16(sample, format);
            if (pcm != null && pcm.length > 0) {
                clipCache.put(sound, new PcmClip(pcm, Math.round(format.getSampleRate()), format.getChannels()));
            }
        } catch (Exception ignored) {
        }
    }

    public void onStaticSoundClosed(StaticSound sound) {
        if (sound != null) {
            clipCache.remove(sound);
        }
    }

    public void onListenerTransform(SoundListenerTransform transform) {
        if (transform == null) return;
        this.listenerPos = transform.position();
        this.listenerRight = transform.right();
    }

    public void onSourceBuffer(Source source, StaticSound sound) {
        if (source == null) return;
        VoiceState v = voices.computeIfAbsent(source, k -> new VoiceState());
        v.streaming = false;
        v.streamQueue.clear();
        v.clip = sound != null ? clipCache.get(sound) : null;
        v.samplePos = 0.0;
    }

    public AudioStream wrapAudioStream(Source source, AudioStream delegate) {
        if (source == null || delegate == null) return delegate;
        VoiceState v = voices.computeIfAbsent(source, k -> new VoiceState());
        v.clip = null;
        v.streaming = true;
        v.streamQueue.clear();
        v.streamFrac = 0.0;
        return new AudioStream() {
            @Override
            public AudioFormat getFormat() {
                return delegate.getFormat();
            }

            @Override
            public ByteBuffer read(int size) throws IOException {
                ByteBuffer buf = delegate.read(size);
                if (active.get() && buf != null && buf.hasRemaining()) {
                    AudioFormat fmt = delegate.getFormat();
                    if (fmt != null) {
                        short[] pcm = decodeToPcm16(buf, fmt);
                        if (pcm != null && pcm.length > 0) {
                            v.streamQueue.offer(new StreamChunk(pcm, Math.round(fmt.getSampleRate()), fmt.getChannels()));
                        }
                    }
                }
                return buf;
            }

            @Override
            public void close() throws IOException {
                v.playing = false;
                v.streamQueue.clear();
                delegate.close();
            }
        };
    }

    public void onSourcePlay(Source source) {
        if (source == null) return;
        VoiceState v = voices.computeIfAbsent(source, k -> new VoiceState());
        v.samplePos = 0.0;
        v.paused = false;
        v.playing = true;
    }

    public void onSourcePause(Source source) {
        VoiceState v = voices.get(source);
        if (v != null) v.paused = true;
    }

    public void onSourceResume(Source source) {
        VoiceState v = voices.get(source);
        if (v != null) v.paused = false;
    }

    public void onSourceStop(Source source) {
        VoiceState v = voices.get(source);
        if (v != null) {
            v.playing = false;
            v.streamQueue.clear();
        }
    }

    public void onSourceClose(Source source) {
        if (source != null) {
            voices.remove(source);
        }
    }

    public void onSourcePosition(Source source, Vec3d pos) {
        if (source == null || pos == null) return;
        voices.computeIfAbsent(source, k -> new VoiceState()).pos = pos;
    }

    public void onSourceVolume(Source source, float volume) {
        if (source == null) return;
        voices.computeIfAbsent(source, k -> new VoiceState()).volume = Math.max(0.0F, volume);
    }

    public void onSourcePitch(Source source, float pitch) {
        if (source == null) return;
        voices.computeIfAbsent(source, k -> new VoiceState()).pitch = Math.max(0.1F, Math.min(4.0F, pitch));
    }

    public void onSourceLooping(Source source, boolean looping) {
        if (source == null) return;
        voices.computeIfAbsent(source, k -> new VoiceState()).looping = looping;
    }

    public void onSourceRelative(Source source, boolean relative) {
        if (source == null) return;
        voices.computeIfAbsent(source, k -> new VoiceState()).relative = relative;
    }

    public void onSourceAttenuation(Source source, float attenuation) {
        if (source == null) return;
        VoiceState v = voices.computeIfAbsent(source, k -> new VoiceState());
        v.attenuation = Math.max(0.1F, attenuation);
        v.attenuate = true;
    }

    public void onSourceDisableAttenuation(Source source) {
        if (source == null) return;
        voices.computeIfAbsent(source, k -> new VoiceState()).attenuate = false;
    }

    // -------------------------------------------------------------------------
    // Recording Session Control
    // -------------------------------------------------------------------------
    public synchronized boolean startSession(File wavOutFile, long syncStartNs) {
        if (active.get()) stopSession();
        if (wavOutFile == null) return false;
        if (wavOutFile.getParentFile() != null) wavOutFile.getParentFile().mkdirs();

        activeWavFile = wavOutFile;
        startNs = syncStartNs > 0L ? syncStartNs : System.nanoTime();
        totalStereoFramesWritten = 0L;
        nonZeroSampleCount = 0L;
        active.set(true);

        mixerThread = new Thread(this::mixLoop, "jello-game-audio-mixer");
        mixerThread.setDaemon(true);
        mixerThread.start();
        return true;
    }

    public synchronized File stopSession() {
        if (!active.compareAndSet(true, false)) {
            return activeWavFile;
        }
        Thread t = mixerThread;
        mixerThread = null;
        if (t != null) {
            try {
                t.join(2000L);
            } catch (InterruptedException ignored) {
            }
        }
        return activeWavFile;
    }

    public long getNonZeroSampleCount() {
        return nonZeroSampleCount;
    }

    public long getTotalStereoFramesWritten() {
        return totalStereoFramesWritten;
    }

    private void mixLoop() {
        File wavFile = activeWavFile;
        if (wavFile == null) return;
        long dataBytes = 0L;

        try (BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(wavFile), 65536)) {
            // Write placeholder 44-byte RIFF WAV header (patched cleanly on close)
            out.write(new byte[44]);

            final int maxChunkFrames = 2048;
            float[] mixL = new float[maxChunkFrames];
            float[] mixR = new float[maxChunkFrames];
            byte[] pcmBytes = new byte[maxChunkFrames * 4];

            while (active.get()) {
                long elapsedNs = Math.max(0L, System.nanoTime() - startNs);
                long targetFrames = (long) ((elapsedNs * (double) SAMPLE_RATE) / 1_000_000_000.0);
                long pending = targetFrames - totalStereoFramesWritten;
                if (pending < 240) {
                    try {
                        Thread.sleep(6L);
                    } catch (InterruptedException ignored) {
                    }
                    continue;
                }

                while (pending > 0) {
                    int n = (int) Math.min(maxChunkFrames, pending);
                    mixChunk(mixL, mixR, n);
                    int byteOff = 0;
                    for (int i = 0; i < n; i++) {
                        short sL = floatToPcm16(mixL[i]);
                        short sR = floatToPcm16(mixR[i]);
                        if (sL != 0 || sR != 0) nonZeroSampleCount++;
                        pcmBytes[byteOff++] = (byte) (sL & 0xFF);
                        pcmBytes[byteOff++] = (byte) ((sL >>> 8) & 0xFF);
                        pcmBytes[byteOff++] = (byte) (sR & 0xFF);
                        pcmBytes[byteOff++] = (byte) ((sR >>> 8) & 0xFF);
                    }
                    out.write(pcmBytes, 0, n * 4);
                    dataBytes += (long) n * 4L;
                    totalStereoFramesWritten += n;
                    pending -= n;
                }
            }

            // Final flush up to exact stop timestamp
            long finalElapsedNs = Math.max(0L, System.nanoTime() - startNs);
            long finalTarget = (long) ((finalElapsedNs * (double) SAMPLE_RATE) / 1_000_000_000.0);
            long tail = Math.min(SAMPLE_RATE / 2, Math.max(0L, finalTarget - totalStereoFramesWritten));
            while (tail > 0) {
                int n = (int) Math.min(maxChunkFrames, tail);
                mixChunk(mixL, mixR, n);
                int byteOff = 0;
                for (int i = 0; i < n; i++) {
                    short sL = floatToPcm16(mixL[i]);
                    short sR = floatToPcm16(mixR[i]);
                    if (sL != 0 || sR != 0) nonZeroSampleCount++;
                    pcmBytes[byteOff++] = (byte) (sL & 0xFF);
                    pcmBytes[byteOff++] = (byte) ((sL >>> 8) & 0xFF);
                    pcmBytes[byteOff++] = (byte) (sR & 0xFF);
                    pcmBytes[byteOff++] = (byte) ((sR >>> 8) & 0xFF);
                }
                out.write(pcmBytes, 0, n * 4);
                dataBytes += (long) n * 4L;
                totalStereoFramesWritten += n;
                tail -= n;
            }
            out.flush();
        } catch (Exception e) {
            Client.LOGGER.warn("GameAudioCapture mixer error", e);
        }

        patchWavHeader(wavFile, dataBytes);
    }

    private void mixChunk(float[] outL, float[] outR, int frames) {
        for (int i = 0; i < frames; i++) {
            outL[i] = 0.0F;
            outR[i] = 0.0F;
        }

        float masterVol = 1.0F;
        try {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (mc != null && mc.options != null) {
                masterVol = Math.max(0.0F, Math.min(1.0F, mc.options.getSoundVolume(SoundCategory.MASTER)));
            }
        } catch (Exception ignored) {
        }
        if (masterVol <= 0.0005F) return;

        Vec3d lPos = listenerPos;
        Vec3d lRight = listenerRight;

        for (VoiceState v : voices.values()) {
            if (!v.playing || v.paused || v.volume <= 0.0005F) continue;

            float gain = v.volume * masterVol;
            float pan = 0.0F;
            if (!v.relative) {
                Vec3d delta = v.pos.subtract(lPos);
                double dist = delta.length();
                if (v.attenuate && v.attenuation > 0.0F) {
                    float atten = 1.0F - (float) Math.min(1.0, dist / v.attenuation);
                    if (atten <= 0.0005F) continue;
                    gain *= atten;
                }
                if (dist > 0.05) {
                    pan = (float) Math.max(-1.0, Math.min(1.0, delta.normalize().dotProduct(lRight)));
                }
            }

            double angle = (pan + 1.0) * (Math.PI * 0.25);
            float gainL = gain * (float) Math.cos(angle) * 1.4142F;
            float gainR = gain * (float) Math.sin(angle) * 1.4142F;

            if (v.streaming) {
                mixStreamingVoice(v, outL, outR, frames, gainL, gainR);
            } else {
                PcmClip clip = v.clip;
                if (clip == null || clip.frameCount <= 0) continue;
                double step = ((double) clip.sampleRate / (double) SAMPLE_RATE) * v.pitch;
                for (int i = 0; i < frames; i++) {
                    int idx = (int) v.samplePos;
                    if (idx >= clip.frameCount) {
                        if (v.looping) {
                            v.samplePos %= clip.frameCount;
                            idx = (int) v.samplePos;
                        } else {
                            v.playing = false;
                            break;
                        }
                    }
                    int nextIdx = (idx + 1 < clip.frameCount) ? (idx + 1) : (v.looping ? 0 : idx);
                    float frac = (float) (v.samplePos - idx);

                    if (clip.channels == 1) {
                        float s = (clip.samples[idx] + (clip.samples[nextIdx] - clip.samples[idx]) * frac) / 32768.0F;
                        outL[i] += s * gainL;
                        outR[i] += s * gainR;
                    } else {
                        int b0 = idx * 2;
                        int b1 = nextIdx * 2;
                        float sL = (clip.samples[b0] + (clip.samples[b1] - clip.samples[b0]) * frac) / 32768.0F;
                        float sR = (clip.samples[b0 + 1] + (clip.samples[b1 + 1] - clip.samples[b0 + 1]) * frac) / 32768.0F;
                        outL[i] += sL * gain;
                        outR[i] += sR * gain;
                    }
                    v.samplePos += step;
                }
            }
        }
    }

    private void mixStreamingVoice(VoiceState v, float[] outL, float[] outR, int frames, float gainL, float gainR) {
        for (int i = 0; i < frames; i++) {
            StreamChunk chunk = v.streamQueue.peek();
            while (chunk != null && chunk.frameOffset >= chunk.totalFrames()) {
                v.streamQueue.poll();
                chunk = v.streamQueue.peek();
            }
            if (chunk == null) break;

            int idx = chunk.frameOffset;
            if (chunk.channels == 1) {
                float s = chunk.samples[idx] / 32768.0F;
                outL[i] += s * gainL;
                outR[i] += s * gainR;
            } else {
                int b = idx * 2;
                float gain = Math.max(gainL, gainR) * 0.7071F;
                outL[i] += (chunk.samples[b] / 32768.0F) * gain;
                outR[i] += (chunk.samples[b + 1] / 32768.0F) * gain;
            }
            double step = ((double) chunk.sampleRate / (double) SAMPLE_RATE) * v.pitch;
            v.streamFrac += step;
            int adv = (int) v.streamFrac;
            if (adv > 0) {
                chunk.frameOffset += adv;
                v.streamFrac -= adv;
            }
        }
    }

    private static short floatToPcm16(float sample) {
        // Gentle soft-clipping limiter above 0.88 prevents harsh digital clipping on loud explosions
        float limited = sample;
        float abs = Math.abs(sample);
        if (abs > 0.88F) {
            limited = (float) Math.tanh(sample);
        }
        int v = Math.round(limited * 32767.0F);
        if (v > 32767) v = 32767;
        if (v < -32768) v = -32768;
        return (short) v;
    }

    private static short[] decodeToPcm16(ByteBuffer src, AudioFormat format) {
        ByteBuffer dup = src.duplicate();
        int bytes = dup.remaining();
        if (bytes <= 0) return null;
        int bits = format.getSampleSizeInBits();
        boolean bigEndian = format.isBigEndian();

        if (bits == 16) {
            int count = bytes / 2;
            short[] out = new short[count];
            dup.order(bigEndian ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < count; i++) {
                out[i] = dup.getShort();
            }
            return out;
        } else if (bits == 8) {
            short[] out = new short[bytes];
            for (int i = 0; i < bytes; i++) {
                int unsigned = dup.get() & 0xFF;
                out[i] = (short) ((unsigned - 128) << 8);
            }
            return out;
        }
        return null;
    }

    private static void patchWavHeader(File wavFile, long dataBytes) {
        if (wavFile == null || !wavFile.isFile()) return;
        try (RandomAccessFile raf = new RandomAccessFile(wavFile, "rw")) {
            ByteBuffer hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            int byteRate = SAMPLE_RATE * CHANNELS * 2;
            short blockAlign = (short) (CHANNELS * 2);
            hdr.put("RIFF".getBytes());
            hdr.putInt((int) (36L + dataBytes));
            hdr.put("WAVE".getBytes());
            hdr.put("fmt ".getBytes());
            hdr.putInt(16); // PCM chunk size
            hdr.putShort((short) 1); // PCM format
            hdr.putShort((short) CHANNELS);
            hdr.putInt(SAMPLE_RATE);
            hdr.putInt(byteRate);
            hdr.putShort(blockAlign);
            hdr.putShort((short) 16); // bits per sample
            hdr.put("data".getBytes());
            hdr.putInt((int) dataBytes);
            raf.seek(0);
            raf.write(hdr.array());
        } catch (Exception e) {
            Client.LOGGER.warn("Failed to patch WAV header for {}", wavFile.getName(), e);
        }
    }
}
