package com.faulttolerant.tasks;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MediaProcessorIntegrationTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void transcodesVideoAndCreatesNonEmptyMp4Output() throws Exception {
        Path input = temporaryDirectory.resolve("input.mp4");
        Path outputDirectory = temporaryDirectory.resolve("output");
        Process fixture = new ProcessBuilder(
                "ffmpeg", "-nostdin", "-y",
                "-f", "lavfi", "-i", "color=c=black:s=64x64:d=1",
                "-c:v", "libx264", "-pix_fmt", "yuv420p", input.toString()
        ).redirectErrorStream(true).start();

        int fixtureExit = fixture.waitFor();
        assertTrue(fixtureExit == 0 && Files.size(input) > 0,
                "FFmpeg must generate the test video");

        Path output = new MediaProcessor("ffmpeg").process(input, outputDirectory);
        assertTrue(Files.isRegularFile(output));
        assertTrue(Files.size(output) > 0);
        assertTrue(output.getFileName().toString().equals("processed.mp4"));
    }
}
