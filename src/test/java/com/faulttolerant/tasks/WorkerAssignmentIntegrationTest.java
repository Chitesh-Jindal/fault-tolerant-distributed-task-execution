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
        UUID workerId = UUID.randomUUID();
        mockMvc.perform(post("/api/workers/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"workerId":"%s","workerName":"stale-worker"}
                                """.formatted(workerId)))
                .andExpect(status().isCreated());

        MockMultipartFile file = new MockMultipartFile(
                "file", "stale-worker.mp4", "video/mp4", "input".getBytes());
        String response = mockMvc.perform(multipart("/api/tasks").file(file))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(response).get("taskId").asText());

        mockMvc.perform(post("/api/workers/{workerId}/tasks/next", workerId))
                .andExpect(status().isOk());

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE task SET status = 'QUEUED', assigned_worker_id = NULL WHERE task_id = ?")) {
            statement.setObject(1, taskId);
            statement.executeUpdate();
        }

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                        "/api/workers/{workerId}/tasks/{taskId}/output", workerId, taskId)
                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                        .content("stale output".getBytes()))
                .andExpect(status().isConflict());

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT output_directory FROM task WHERE task_id = ?")) {
            statement.setObject(1, taskId);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals(false, java.nio.file.Files.exists(
                        java.nio.file.Path.of(result.getString("output_directory")).resolve("processed.mp4")));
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
}
