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
        boolean realtimeInput = Boolean.parseBoolean(env("MEDIA_PROCESSING_REALTIME", "false"));
        UUID workerId = UUID.randomUUID();
        String workerName = env("WORKER_NAME", "worker-" + workerId.toString().substring(0, 8));

        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();

        registerWithRetry(client, coordinatorUrl, workerId, workerName);

        ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor();
        heartbeat.scheduleAtFixedRate(() -> {
            try {
                post(client, coordinatorUrl + "/api/workers/" + workerId + "/heartbeat", "");
            } catch (Exception exception) {
                System.err.println("Heartbeat failed: " + exception.getMessage());
            }
        }, 0, 10, TimeUnit.SECONDS);

        Runtime.getRuntime().addShutdownHook(new Thread(heartbeat::shutdownNow));

        try {
            while (!Thread.currentThread().isInterrupted()) {
                JsonNode task = getNextTask(client, coordinatorUrl, workerId);
                if (task == null) {
                    Thread.sleep(2000);
                    continue;
                }

                UUID taskId = UUID.fromString(task.get("taskId").asText());
                System.out.println("Claimed task: " + taskId);
                Path workerWorkspace = Files.createTempDirectory("worker-task-" + taskId + "-");
                try {
                    Path input = workerWorkspace.resolve(task.path("inputFileName").asText("input-video"));
                    downloadInput(client, coordinatorUrl, workerId, taskId, input);
                    Path outputDirectory = workerWorkspace.resolve("output");
                    Path output = new MediaProcessor(ffmpegPath, realtimeInput).process(input, outputDirectory);
                    uploadOutput(client, coordinatorUrl, workerId, taskId, output);
                    System.out.println("Media output uploaded for task: " + taskId);
                    post(client, coordinatorUrl + "/api/workers/" + workerId
                            + "/tasks/" + taskId + "/complete", "");
                    System.out.println("Completed task: " + taskId);
                } catch (Exception exception) {
                    System.err.println("Task failed: " + taskId + " - " + exception.getMessage());
                    post(client, coordinatorUrl + "/api/workers/" + workerId
                            + "/tasks/" + taskId + "/fail", "");
                } finally {
                    try (var paths = Files.walk(workerWorkspace)) {
                        for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                            Files.deleteIfExists(path);
                        }
                    }
                }
            }
        } finally {
            heartbeat.shutdownNow();
        }
    }

    private static void registerWithRetry(HttpClient client, String coordinatorUrl,
                                           UUID workerId, String workerName) throws InterruptedException {
        String url = coordinatorUrl + "/api/workers/register";
        String body;
        try {
            body = JSON.writeValueAsString(Map.of("workerId", workerId, "workerName", workerName));
        } catch (IOException exception) {
            throw new IllegalStateException("Could not create worker registration request.", exception);
        }

        while (!Thread.currentThread().isInterrupted()) {
            try {
                post(client, url, body);
                System.out.println("Worker registered: " + workerName + " (" + workerId + ")");
                return;
            } catch (IOException exception) {
                System.err.println("Coordinator is not ready; worker registration will retry in 5 seconds: "
                        + exception.getMessage());
                Thread.sleep(5000);
            }
        }
        throw new InterruptedException("Worker registration was interrupted.");
    }

    private static void downloadInput(HttpClient client, String baseUrl, UUID workerId, UUID taskId, Path destination)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/workers/" + workerId + "/tasks/" + taskId + "/input"))
                .timeout(Duration.ofMinutes(5))
                .GET().build();
        HttpResponse<Path> response = client.send(request, HttpResponse.BodyHandlers.ofFile(destination));
        if (response.statusCode() != 200) {
            Files.deleteIfExists(destination);
            throw new IOException("Input download failed with HTTP " + response.statusCode());
        }
    }

    private static void uploadOutput(HttpClient client, String baseUrl, UUID workerId, UUID taskId, Path output)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/workers/" + workerId + "/tasks/" + taskId + "/output"))
                .timeout(Duration.ofMinutes(5))
                .header("Content-Type", "application/octet-stream")
                .PUT(HttpRequest.BodyPublishers.ofFile(output))
                .build();
        HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
        if (response.statusCode() != 204) {
            throw new IOException("Output upload failed with HTTP " + response.statusCode());
        }
    }

    private static JsonNode getNextTask(HttpClient client, String baseUrl, UUID workerId)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/workers/" + workerId + "/tasks/next"))
                .timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.noBody())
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
