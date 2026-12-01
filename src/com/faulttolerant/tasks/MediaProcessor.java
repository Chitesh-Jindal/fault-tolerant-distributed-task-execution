package com.faulttolerant.tasks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Converts an input video into an H.264/AAC MP4 using FFmpeg. */
public class MediaProcessor {
    private final String ffmpegExecutable;
    private final String encodingPreset;

    public MediaProcessor(String ffmpegExecutable) {
        this(ffmpegExecutable, "veryfast");
    }

    public MediaProcessor(String ffmpegExecutable, String encodingPreset) {
        this.ffmpegExecutable = ffmpegExecutable;
        this.encodingPreset = encodingPreset;
    }

    public Path process(Path inputPath, Path outputDirectory)
            throws IOException, InterruptedException {
        Path input = inputPath.toAbsolutePath().normalize();
        Path outputRoot = outputDirectory.toAbsolutePath().normalize();
        if (!Files.isRegularFile(input) || !Files.isReadable(input)) {
            throw new IOException("Input video is missing or unreadable: " + input);
        }

        Files.createDirectories(outputRoot);
        Path output = outputRoot.resolve("processed.mp4");
        Process process = new ProcessBuilder(
                ffmpegExecutable, "-nostdin", "-y", "-i", input.toString(),
                "-c:v", "libx264", "-preset", encodingPreset,
                "-c:a", "aac", "-movflags", "+faststart", output.toString()
        ).inheritIO().start();

        int exitCode = process.waitFor();
        if (exitCode != 0 || !Files.isRegularFile(output) || Files.size(output) == 0) {
            throw new IOException("FFmpeg processing failed with exit code " + exitCode);
        }
        return output;
    }
}
