package com.faulttolerant.tasks;

import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

/** Stores task metadata permanently in PostgreSQL. */
@Repository
public class TaskRepository {
    private static final String INSERT_TASK_SQL = """
            INSERT INTO task (
                task_id,
                original_input_path,
                input_path,
                output_directory,
                status
            )
            VALUES (?, ?, ?, ?, ?)
            """;

    public void save(Task task) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(INSERT_TASK_SQL)) {

            statement.setObject(1, UUID.fromString(task.getTaskId()));
            statement.setString(2, task.getOriginalInputPath().toString());
            statement.setString(3, task.getInputPath().toString());
            statement.setString(4, task.getWorkspacePath().toString());
            statement.setString(5, task.getStatus().name());

            int rowsInserted = statement.executeUpdate();
            if (rowsInserted != 1) {
                throw new SQLException("Expected to insert one task row, but inserted " + rowsInserted);
            }
        }
    }
}
