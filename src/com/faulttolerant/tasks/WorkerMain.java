package com.faulttolerant.tasks;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Standalone worker process. Polls the coordinator, transcodes assigned videos
 * with FFmpeg, and reports completion or failure.
 */
public class WorkerMain {
    private static final ObjectMapper JSON = new ObjectMapper();

    public static void main(String[] args) throws Exception {
        String coordinatorUrl = env("COORDINATOR_URL", "http://localhost:8080");
        String ffmpegPath = env("FFMPEG_PATH", "ffmpeg");
        UUID workerId = UUID.randomUUID();
        String workerName = env("WORKER_NAME", "worker-" + workerId.toString().substring(0, 8));

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        post(client, coordinatorUrl + "/api/workers/register",
                JSON.writeValueAsString(Map.of("workerId", workerId, "workerName", workerName)));

        ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor();
        heartbeat.scheduleAtFixedRate(() -> {
            try {
                post(client, coordinatorUrl + "/api/workers/" + workerId + "/heartbeat", "");
            } catch (Exception exception) {
                System.err.println("Heartbeat failed: " + exception.getMessage());
            }
        }, 0, 10, TimeUnit.SECONDS);

        Runtime.getRuntime().addShutdownHook(new Thread(heartbeat::shutdownNow));

        System.out.println("Worker registered: " + workerName + " (" + workerId + ")");
        try {
            while (!Thread.currentThread().isInterrupted()) {
                JsonNode task = getNextTask(client, coordinatorUrl, workerId);
                if (task == null) {
                    Thread.sleep(2000);
                    continue;
                }

                UUID taskId = UUID.fromString(task.get("taskId").asText());
                try {
                    transcode(task, ffmpegPath);
                    post(client, coordinatorUrl + "/api/workers/" + workerId
                            + "/tasks/" + taskId + "/complete", "");
                    System.out.println("Completed task: " + taskId);
                } catch (Exception exception) {
                    System.err.println("Task failed: " + taskId + " - " + exception.getMessage());
                    post(client, coordinatorUrl + "/api/workers/" + workerId
                            + "/tasks/" + taskId + "/fail", "");
                }
            }
        } finally {
            heartbeat.shutdownNow();
        }
    }

    private static JsonNode getNextTask(HttpClient client, String baseUrl, UUID workerId)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/workers/" + workerId + "/tasks/next"))
                .timeout(Duration.ofSeconds(15))
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 204) {
            return null;
        }
        if (response.statusCode() != 200) {
            throw new IOException("Task polling failed with HTTP " + response.statusCode());
        }
        return JSON.readTree(response.body());
    }

    private static void transcode(JsonNode task, String ffmpegPath)
            throws IOException, InterruptedException {
        Path input = Path.of(task.get("inputPath").asText()).toAbsolutePath().normalize();
        Path outputDirectory = Path.of(task.get("outputDirectory").asText())
                .toAbsolutePath().normalize();

        if (!Files.isRegularFile(input) || !Files.isReadable(input)) {
            throw new IOException("Assigned input file is missing or unreadable: " + input);
        }
        Files.createDirectories(outputDirectory);
        Path output = outputDirectory.resolve("processed.mp4");

        Process process = new ProcessBuilder(
                ffmpegPath, "-nostdin", "-y", "-i", input.toString(),
                "-c:v", "libx264", "-preset", "veryfast",
                "-c:a", "aac", "-movflags", "+faststart", output.toString()
        ).inheritIO().start();

        int exitCode = process.waitFor();
        if (exitCode != 0 || !Files.isRegularFile(output) || Files.size(output) == 0) {
            throw new IOException("FFmpeg processing failed with exit code " + exitCode);
        }
    }

    private static void post(HttpClient client, String url, String body)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("Request to " + url + " failed with HTTP " + response.statusCode());
        }
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }
}
