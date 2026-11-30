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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "tasks.root=target/test-task-workspaces")
@AutoConfigureMockMvc
class WorkerFailureIntegrationTest {
    @Autowired
    private MockMvc mockMvc;

    @Test
    void failedTaskIsRecordedAndWorkerReturnsToIdle() throws Exception {
        UUID workerId = UUID.randomUUID();
        String workerJson = """
                {"workerId":"%s","workerName":"failure-test-worker"}
                """.formatted(workerId);

        mockMvc.perform(post("/api/workers/register")
                        .contentType(MediaType.APPLICATION_JSON).content(workerJson))
                .andExpect(status().isCreated());

        MockMultipartFile file = new MockMultipartFile(
                "file", "failure-test.mp4", "video/mp4", "invalid media".getBytes());
        String submission = mockMvc.perform(multipart("/api/tasks").file(file))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(submission.replaceAll(
                "(?s).*\\\"taskId\\\":\\\"([^\\\"]+)\\\".*", "$1"));

        mockMvc.perform(post("/api/workers/{workerId}/tasks/next", workerId))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/workers/{workerId}/tasks/{taskId}/fail", workerId, taskId))
                .andExpect(status().isNoContent());

        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT status, assigned_worker_id, attempt_count FROM task WHERE task_id = ?")) {
                statement.setObject(1, taskId);
                try (ResultSet result = statement.executeQuery()) {
                    assertTrue(result.next());
                    assertEquals("QUEUED", result.getString("status"));
                    assertEquals(null, result.getObject("assigned_worker_id"));
                    assertEquals(1, result.getInt("attempt_count"));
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
