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

@SpringBootTest(properties = {
        "tasks.root=target/test-task-workspaces",
        "workers.recovery-interval-ms=3600000"
})
@AutoConfigureMockMvc
class WorkerRecoveryIntegrationTest {
    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WorkerRecoveryService recoveryService;

    @Test
    void staleWorkerIsMarkedOfflineAndItsTaskIsRequeued() throws Exception {
        UUID failedWorkerId = UUID.randomUUID();
        UUID replacementWorkerId = UUID.randomUUID();
        register(failedWorkerId, "failed-worker");

        MockMultipartFile file = new MockMultipartFile(
                "file", "recovery-test.mp4", "video/mp4", "test media".getBytes());
        String submission = mockMvc.perform(multipart("/api/tasks").file(file))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(submission.replaceAll(
                "(?s).*\\\"taskId\\\":\\\"([^\\\"]+)\\\".*", "$1"));

        mockMvc.perform(post("/api/workers/{workerId}/tasks/next", failedWorkerId))
                .andExpect(status().isOk());

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE worker SET last_heartbeat = CURRENT_TIMESTAMP - INTERVAL '2 minutes' WHERE worker_id = ?")) {
            statement.setObject(1, failedWorkerId);
            statement.executeUpdate();
        }

        recoveryService.recoverNow();

        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT status, assigned_worker_id FROM task WHERE task_id = ?")) {
                statement.setObject(1, taskId);
                try (ResultSet result = statement.executeQuery()) {
                    assertTrue(result.next());
                    assertEquals("QUEUED", result.getString("status"));
                    assertEquals(null, result.getObject("assigned_worker_id"));
                }
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT status FROM worker WHERE worker_id = ?")) {
                statement.setObject(1, failedWorkerId);
                try (ResultSet result = statement.executeQuery()) {
                    assertTrue(result.next());
                    assertEquals("OFFLINE", result.getString("status"));
                }
            }
        }

        register(replacementWorkerId, "replacement-worker");
        mockMvc.perform(post("/api/workers/{workerId}/tasks/next", replacementWorkerId))
                .andExpect(status().isOk());

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT status, assigned_worker_id FROM task WHERE task_id = ?")) {
            statement.setObject(1, taskId);
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals("RUNNING", result.getString("status"));
                assertEquals(replacementWorkerId, result.getObject("assigned_worker_id", UUID.class));
            }
        } finally {
            try (Connection connection = DatabaseConnection.getConnection()) {
                try (PreparedStatement statement = connection.prepareStatement("DELETE FROM task WHERE task_id = ?")) {
                    statement.setObject(1, taskId);
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM worker WHERE worker_id IN (?, ?)")) {
                    statement.setObject(1, failedWorkerId);
                    statement.setObject(2, replacementWorkerId);
                    statement.executeUpdate();
                }
            }
        }
    }

    private void register(UUID workerId, String name) throws Exception {
        String body = """
                {"workerId":"%s","workerName":"%s"}
                """.formatted(workerId, name);
        mockMvc.perform(post("/api/workers/register")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
    }
}
