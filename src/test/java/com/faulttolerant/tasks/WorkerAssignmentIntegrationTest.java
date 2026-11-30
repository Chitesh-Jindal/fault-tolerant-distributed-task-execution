package com.faulttolerant.tasks;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "tasks.root=target/test-task-workspaces")
@AutoConfigureMockMvc
class WorkerAssignmentIntegrationTest {
    @Autowired
    private MockMvc mockMvc;


    @Test
    void staleWorkerCannotPublishOutputAfterTaskIsRequeued() throws Exception {
        UUID staleWorkerId = UUID.randomUUID();
        UUID replacementWorkerId = UUID.randomUUID();
        registerWorker(staleWorkerId, "stale-worker");

        MockMultipartFile file = new MockMultipartFile(
                "file", "stale-worker.mp4", "video/mp4", "input".getBytes());
        String response = mockMvc.perform(multipart("/api/tasks").file(file))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(response).get("taskId").asText());

        mockMvc.perform(post("/api/workers/{workerId}/tasks/next", staleWorkerId))
                .andExpect(status().isOk());

        // Simulate recovery: revoke the old assignment and mark its worker offline.
        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE task SET status = 'QUEUED', assigned_worker_id = NULL WHERE task_id = ?")) {
                statement.setObject(1, taskId);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE worker SET status = 'OFFLINE' WHERE worker_id = ?")) {
                statement.setObject(1, staleWorkerId);
                statement.executeUpdate();
            }
        }

        registerWorker(replacementWorkerId, "replacement-worker");
        mockMvc.perform(post("/api/workers/{workerId}/tasks/next", replacementWorkerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.taskId").value(taskId.toString()));

        // The old worker must not overwrite output after another worker owns the task.
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                        "/api/workers/{workerId}/tasks/{taskId}/output", staleWorkerId, taskId)
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .content("stale output".getBytes()))
                .andExpect(status().isConflict());

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT output_directory, assigned_worker_id, status FROM task WHERE task_id = ?")) {
            statement.setObject(1, taskId);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(replacementWorkerId, result.getObject("assigned_worker_id", UUID.class));
                assertEquals("RUNNING", result.getString("status"));
                assertEquals(false, java.nio.file.Files.exists(
                        java.nio.file.Path.of(result.getString("output_directory")).resolve("processed.mp4")));
            }
        } finally {
            try (Connection connection = DatabaseConnection.getConnection()) {
                try (PreparedStatement statement = connection.prepareStatement("DELETE FROM task WHERE task_id = ?")) {
                    statement.setObject(1, taskId);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM worker WHERE worker_id IN (?, ?)")) {
                    statement.setObject(1, staleWorkerId);
                    statement.setObject(2, replacementWorkerId);
                    statement.executeUpdate();
                }
            }
        }
    }

    private void registerWorker(UUID workerId, String workerName) throws Exception {
        mockMvc.perform(post("/api/workers/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"workerId":"%s","workerName":"%s"}
                                """.formatted(workerId, workerName)))
                .andExpect(status().isCreated());
    }

    @Test
    void registeredWorkerClaimsQueuedTaskExactlyOnce() throws Exception {
        UUID workerId = UUID.randomUUID();
        String workerJson = """
                {"workerId":"%s","workerName":"test-worker"}
                """.formatted(workerId);

        mockMvc.perform(post("/api/workers/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(workerJson))
                .andExpect(status().isCreated());

        MockMultipartFile file = new MockMultipartFile(
                "file", "worker-test.mp4", "video/mp4",
                "test media".getBytes()
        );
        String submission = mockMvc.perform(multipart("/api/tasks").file(file))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andReturn().getResponse().getContentAsString();
        String taskIdText = submission.replaceAll(
                "(?s).*\\\"taskId\\\":\\\"([^\\\"]+)\\\".*", "$1");
        UUID taskId = UUID.fromString(taskIdText);

        mockMvc.perform(post("/api/workers/{workerId}/tasks/next", workerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.taskId").value(taskId.toString()))
                .andExpect(jsonPath("$.inputFileName").value("worker-test.mp4"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                        "/api/workers/{workerId}/tasks/{taskId}/input", workerId, taskId))
                .andExpect(status().isOk())
                .andExpect(content().bytes("test media".getBytes()));

        mockMvc.perform(post("/api/workers/{workerId}/tasks/{taskId}/complete", workerId, taskId))
                .andExpect(status().isConflict());

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                        "/api/workers/{workerId}/tasks/{taskId}/output", workerId, taskId)
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .content("processed video".getBytes()))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/workers/{workerId}/tasks/next", workerId))
                .andExpect(status().isNoContent());

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT output_directory FROM task WHERE task_id = ?")) {
            statement.setObject(1, taskId);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(true, java.nio.file.Files.exists(
                        java.nio.file.Path.of(result.getString("output_directory")).resolve("processed.mp4")));
            }
        }

        mockMvc.perform(post("/api/workers/{workerId}/tasks/{taskId}/complete", workerId, taskId))
                .andExpect(status().isNoContent());

        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT status, assigned_worker_id FROM task WHERE task_id = ?")) {
                statement.setObject(1, taskId);
                try (ResultSet result = statement.executeQuery()) {
                    assertTrue(result.next());
                    assertEquals("COMPLETED", result.getString("status"));
                    assertEquals(workerId, result.getObject("assigned_worker_id", UUID.class));
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT status FROM worker WHERE worker_id = ?")) {
                statement.setObject(1, workerId);
                try (ResultSet result = statement.executeQuery()) {
                    assertTrue(result.next());
                    assertEquals("IDLE", result.getString("status"));
                }
            }
        } finally {
            try (Connection connection = DatabaseConnection.getConnection()) {
                try (PreparedStatement statement = connection.prepareStatement("DELETE FROM task WHERE task_id = ?")) {
                    statement.setObject(1, taskId);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement("DELETE FROM worker WHERE worker_id = ?")) {
                    statement.setObject(1, workerId);
                    statement.executeUpdate();
                }
            }
        }
    }

    @Test
    void twoWorkersClaimDifferentTasksConcurrently() throws Exception {
        UUID firstWorkerId = UUID.randomUUID();
        UUID secondWorkerId = UUID.randomUUID();
        UUID firstTaskId = null;
        UUID secondTaskId = null;
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            for (var worker : java.util.List.of(
                    new Object[]{firstWorkerId, "concurrent-worker-1"},
                    new Object[]{secondWorkerId, "concurrent-worker-2"})) {
                String body = """
                        {"workerId":"%s","workerName":"%s"}
                        """.formatted(worker[0], worker[1]);
                mockMvc.perform(post("/api/workers/register")
                                .contentType(MediaType.APPLICATION_JSON).content(body))
                        .andExpect(status().isCreated());
            }

            MockMultipartFile firstFile = new MockMultipartFile(
                    "file", "concurrent-task-1.mp4", "video/mp4", "first input".getBytes());
            String firstSubmission = mockMvc.perform(multipart("/api/tasks").file(firstFile))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            firstTaskId = UUID.fromString(new com.fasterxml.jackson.databind.ObjectMapper()
                    .readTree(firstSubmission).get("taskId").asText());

            MockMultipartFile secondFile = new MockMultipartFile(
                    "file", "concurrent-task-2.mp4", "video/mp4", "second input".getBytes());
            String secondSubmission = mockMvc.perform(multipart("/api/tasks").file(secondFile))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            secondTaskId = UUID.fromString(new com.fasterxml.jackson.databind.ObjectMapper()
                    .readTree(secondSubmission).get("taskId").asText());

            CountDownLatch start = new CountDownLatch(1);
            UUID taskClaimedByFirstWorker = firstTaskId;
            UUID taskClaimedBySecondWorker = secondTaskId;

            Future<String> firstClaim = executor.submit(() -> {
                start.await();
                var response = mockMvc.perform(post(
                                "/api/workers/{workerId}/tasks/next", firstWorkerId))
                        .andReturn().getResponse();
                if (response.getStatus() != 200) {
                    throw new AssertionError("First worker expected HTTP 200 but received "
                            + response.getStatus());
                }
                return new com.fasterxml.jackson.databind.ObjectMapper()
                        .readTree(response.getContentAsString()).get("taskId").asText();
            });

            Future<String> secondClaim = executor.submit(() -> {
                start.await();
                var response = mockMvc.perform(post(
                                "/api/workers/{workerId}/tasks/next", secondWorkerId))
                        .andReturn().getResponse();
                if (response.getStatus() != 200) {
                    throw new AssertionError("Second worker expected HTTP 200 but received "
                            + response.getStatus());
                }
                return new com.fasterxml.jackson.databind.ObjectMapper()
                        .readTree(response.getContentAsString()).get("taskId").asText();
            });

            start.countDown();
            String firstClaimedId = firstClaim.get(10, java.util.concurrent.TimeUnit.SECONDS);
            String secondClaimedId = secondClaim.get(10, java.util.concurrent.TimeUnit.SECONDS);

            assertTrue(!firstClaimedId.equals(secondClaimedId),
                    "Concurrent workers must not receive the same task");

            try (Connection connection = DatabaseConnection.getConnection();
                 PreparedStatement statement = connection.prepareStatement(
                         "SELECT status, assigned_worker_id FROM task WHERE task_id = ?")) {
                statement.setObject(1, UUID.fromString(firstClaimedId));
                try (ResultSet result = statement.executeQuery()) {
                    assertTrue(result.next());
                    assertEquals("RUNNING", result.getString("status"));
                    assertEquals(firstWorkerId, result.getObject("assigned_worker_id", UUID.class));
                }

                statement.setObject(1, UUID.fromString(secondClaimedId));
                try (ResultSet result = statement.executeQuery()) {
                    assertTrue(result.next());
                    assertEquals("RUNNING", result.getString("status"));
                    assertEquals(secondWorkerId, result.getObject("assigned_worker_id", UUID.class));
                }
            }
        } finally {
            executor.shutdownNow();
            try (Connection connection = DatabaseConnection.getConnection()) {
                if (firstTaskId != null) {
                    try (PreparedStatement statement = connection.prepareStatement(
                            "DELETE FROM task WHERE task_id = ?")) {
                        statement.setObject(1, firstTaskId);
                        statement.executeUpdate();
                    }
                }
                if (secondTaskId != null) {
                    try (PreparedStatement statement = connection.prepareStatement(
                            "DELETE FROM task WHERE task_id = ?")) {
                        statement.setObject(1, secondTaskId);
                        statement.executeUpdate();
                    }
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM worker WHERE worker_id IN (?, ?)")) {
                    statement.setObject(1, firstWorkerId);
                    statement.setObject(2, secondWorkerId);
                    statement.executeUpdate();
                }
            }
        }
    }

}
