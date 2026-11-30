package com.faulttolerant.tasks;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "tasks.root=target/test-task-workspaces")
@AutoConfigureMockMvc
class TaskApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void acceptsVideoLargerThanDefaultMultipartLimit() throws Exception {
        byte[] payload = new byte[2 * 1024 * 1024];
        MockMultipartFile file = new MockMultipartFile(
                "file", "large-video.mp4", "video/mp4", payload);

        String response = mockMvc.perform(multipart("/api/tasks").file(file))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andReturn().getResponse().getContentAsString();
        UUID taskId = UUID.fromString(new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(response).get("taskId").asText());

        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement("DELETE FROM task WHERE task_id = ?")) {
            statement.setObject(1, taskId);
            statement.executeUpdate();
        }
    }

    @Test
    void acceptsUploadedFileAndPersistsTask() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "sample-video.mp4", "video/mp4",
                "sample media payload".getBytes()
        );

        String response = mockMvc.perform(multipart("/api/tasks").file(file))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.taskId").isNotEmpty())
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.inputFile").value("sample-video.mp4"))
                .andReturn().getResponse().getContentAsString();

        String taskId = response.replaceAll(
                "(?s).*\\\"taskId\\\":\\\"([^\\\"]+)\\\".*", "$1");
        assertTrue(taskId.matches("[0-9a-fA-F-]{36}"));

        mockMvc.perform(get("/api/tasks/{taskId}", taskId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.taskId").value(taskId))
                .andExpect(jsonPath("$.status").value("QUEUED"))
                .andExpect(jsonPath("$.inputFile").value("sample-video.mp4"));

        mockMvc.perform(get("/api/tasks/{taskId}/result", taskId))
                .andExpect(status().isConflict());

        mockMvc.perform(get("/api/tasks/{taskId}", UUID.randomUUID()))
                .andExpect(status().isNotFound());

        String sql = "SELECT original_input_path, input_path, status FROM task WHERE task_id = ?";
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, UUID.fromString(taskId));
            try (ResultSet result = statement.executeQuery()) {
                assertTrue(result.next(), "Task must be stored in PostgreSQL");
                assertEquals("sample-video.mp4", result.getString("original_input_path"));
                assertEquals("QUEUED", result.getString("status"));
                assertTrue(result.getString("input_path").endsWith("sample-video.mp4"));
            }
        } finally {
            try (Connection connection = DatabaseConnection.getConnection();
                 PreparedStatement cleanup = connection.prepareStatement(
                         "DELETE FROM task WHERE task_id = ?")) {
                cleanup.setObject(1, UUID.fromString(taskId));
                cleanup.executeUpdate();
            }
        }
    }
}
