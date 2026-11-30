package com.faulttolerant.tasks;

import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class TaskRepositoryIntegrationTest {

    @Test
    void savesTaskMetadataToPostgreSql() throws SQLException {
        String taskId = UUID.randomUUID().toString();
        Path originalInput = Path.of("/tmp/source-video.mp4");
        Path copiedInput = Path.of("/tmp/tasks", taskId, "source-video.mp4");
        Path workspace = Path.of("/tmp/tasks", taskId);

        Task task = new Task(
                taskId,
                originalInput,
                copiedInput,
                workspace,
                TaskStatus.ACCEPTED
        );

        TaskRepository repository = new TaskRepository();
        repository.save(task);

        String selectSql = """
                SELECT original_input_path, input_path, output_directory, status
                FROM task
                WHERE task_id = ?
                """;
        String deleteSql = "DELETE FROM task WHERE task_id = ?";

        try (Connection connection = DatabaseConnection.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(selectSql)) {
                statement.setObject(1, UUID.fromString(taskId));
                try (ResultSet result = statement.executeQuery()) {
                    assertNotNull(result);
                    org.junit.jupiter.api.Assertions.assertTrue(result.next(), "Inserted task row should exist");
                    assertEquals(originalInput.toString(), result.getString("original_input_path"));
                    assertEquals(copiedInput.toString(), result.getString("input_path"));
                    assertEquals(workspace.toString(), result.getString("output_directory"));
                    assertEquals("ACCEPTED", result.getString("status"));
                }
            } finally {
                try (PreparedStatement cleanup = connection.prepareStatement(deleteSql)) {
                    cleanup.setObject(1, UUID.fromString(taskId));
                    cleanup.executeUpdate();
                }
            }
        }
    }
}
