package com.faulttolerant.tasks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Converts an input video into an H.264/AAC MP4 using FFmpeg. */
public class MediaProcessor {
    private final String ffmpegExecutable;
    private final boolean realtimeInput;

    public MediaProcessor(String ffmpegExecutable) {
        this(ffmpegExecutable, false);
    }

    /**
     * @param realtimeInput when true, FFmpeg reads the source at its natural
     *                      playback rate. This is useful for demonstrating worker
     *                      failures without changing normal processing by default.
     */
    public MediaProcessor(String ffmpegExecutable, boolean realtimeInput) {
        this.ffmpegExecutable = ffmpegExecutable;
        this.realtimeInput = realtimeInput;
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

        ProcessBuilder command = new ProcessBuilder();
        command.command().add(ffmpegExecutable);
        command.command().add("-nostdin");
        command.command().add("-y");
        if (realtimeInput) {
            command.command().add("-re");
        }
        command.command().addAll(java.util.List.of(
                "-i", input.toString(),
                "-c:v", "libx264", "-preset", "veryfast",
                "-c:a", "aac", "-movflags", "+faststart", output.toString()
        ));

        Process process = command.inheritIO().start();

        int exitCode = process.waitFor();
        if (exitCode != 0 || !Files.isRegularFile(output) || Files.size(output) == 0) {
            throw new IOException("FFmpeg processing failed with exit code " + exitCode);
        }
        return output;
    }
}
