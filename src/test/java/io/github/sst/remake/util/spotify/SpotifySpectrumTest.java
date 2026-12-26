package io.github.sst.remake.util.spotify;

import java.util.Arrays;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class SpotifySpectrumTest {
    public static void main(String[] args) throws Exception {
        var analyzer = new SpotifySpectrum.Analyzer();
        byte[] pcm = new byte[8192];
        assert Arrays.stream(analyzer.analyze(pcm)).sum() == 0;
        var buffer = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < 2048; i++) {
            short sample = (short)(Math.sin(2 * Math.PI * 3 * i / 2048) * 7000);
            buffer.putShort(sample).putShort(sample);
        }
        double[] bands = analyzer.analyze(pcm);
        assert bands.length == 114 && bands[1] > 2.0E7 && bands[5] < 10;
        if (args.length == 0) return;
        try (var capture = new SpotifySpectrum()) {
            int frames = 0, audible = 0, bass = 0;
            double[] previous = null;
            for (int i = 0; i < 160; i++) {
                double[] frame = capture.sample();
                if (frame != null && frame != previous) {
                    frames++;
                    if (Arrays.stream(frame).sum() > 0) audible++;
                    if (Arrays.stream(frame, 0, 3).max().orElse(0) > 1E6) bass++;
                    previous = frame;
                }
                Thread.sleep(40);
            }
            System.out.printf("Loopback frames %d, non-silent %d, bass %d%n", frames, audible, bass);
        }
    }
}
