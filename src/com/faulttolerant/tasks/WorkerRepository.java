package com.faulttolerant.tasks;

import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.UUID;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.io.IOException;

@Repository
public class WorkerRepository {
    public void register(UUID workerId, String workerName) throws SQLException {
        String sql = """
                INSERT INTO worker (worker_id, worker_name, status, last_heartbeat)
                VALUES (?, ?, 'IDLE', CURRENT_TIMESTAMP)
                ON CONFLICT (worker_id) DO UPDATE
                SET worker_name = EXCLUDED.worker_name,
                    status = 'IDLE',
                    last_heartbeat = CURRENT_TIMESTAMP
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, workerId);
            statement.setString(2, workerName);
            statement.executeUpdate();
        }
    }

    public void heartbeat(UUID workerId) throws SQLException {
        String sql = """
                UPDATE worker
                SET status = CASE WHEN status = 'OFFLINE' THEN 'IDLE' ELSE status END,
                    last_heartbeat = CURRENT_TIMESTAMP
                WHERE worker_id = ?
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, workerId);
            if (statement.executeUpdate() != 1) {
                throw new IllegalArgumentException("Worker is not registered.");
            }
        }
    }

    public AssignedTask claimNextTask(UUID workerId) throws SQLException {
        String workerSql = "SELECT status FROM worker WHERE worker_id = ? FOR UPDATE";
        String taskSql = """
                SELECT task_id, input_path, output_directory
                FROM task
                WHERE status = 'QUEUED' AND assigned_worker_id IS NULL
                ORDER BY created_at, task_id
                FOR UPDATE SKIP LOCKED
                LIMIT 1
                """;
        String assignSql = """
                UPDATE task
                SET status = 'RUNNING', assigned_worker_id = ?, attempt_count = attempt_count + 1,
                    updated_at = CURRENT_TIMESTAMP
                WHERE task_id = ?
                """;
        String busySql = """
                UPDATE worker
                SET status = 'BUSY', last_heartbeat = CURRENT_TIMESTAMP
                WHERE worker_id = ?
                """;

        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                String workerStatus;
                try (PreparedStatement statement = connection.prepareStatement(workerSql)) {
                    statement.setObject(1, workerId);
                    try (ResultSet result = statement.executeQuery()) {
                        if (!result.next()) {
                            throw new IllegalArgumentException("Worker is not registered.");
                        }
                        workerStatus = result.getString("status");
                    }
                }

                if (!"IDLE".equals(workerStatus)) {
                    connection.commit();
                    return null;
                }

                AssignedTask task = null;
                try (PreparedStatement statement = connection.prepareStatement(taskSql);
                     ResultSet result = statement.executeQuery()) {
                    if (result.next()) {
                        task = new AssignedTask(
                                result.getObject("task_id", UUID.class),
                                result.getString("input_path"),
                                result.getString("output_directory")
                        );
                    }
                }

                if (task == null) {
                    connection.commit();
                    return null;
                }

                try (PreparedStatement statement = connection.prepareStatement(assignSql)) {
                    statement.setObject(1, workerId);
                    statement.setObject(2, task.taskId());
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement(busySql)) {
                    statement.setObject(1, workerId);
                    statement.executeUpdate();
                }

                connection.commit();
                return task;
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    public TaskFiles getAssignedTaskFiles(UUID workerId, UUID taskId) throws SQLException {
        String sql = """
                SELECT input_path, output_directory
                FROM task
                WHERE task_id = ? AND assigned_worker_id = ? AND status = 'RUNNING'
                """;
        try (Connection connection = DatabaseConnection.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, taskId);
            statement.setObject(2, workerId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new IllegalArgumentException("Task is not assigned to this worker.");
                }
                return new TaskFiles(
                        java.nio.file.Path.of(result.getString("input_path")),
                        java.nio.file.Path.of(result.getString("output_directory")));
            }
        }
    }

    public record TaskFiles(java.nio.file.Path inputPath, java.nio.file.Path outputDirectory) {}

    public void publishOutput(UUID workerId, UUID taskId, Path temporaryOutput) throws SQLException, IOException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                String sql = """
                        SELECT output_directory
                        FROM task
                        WHERE task_id = ? AND assigned_worker_id = ? AND status = 'RUNNING'
                        FOR UPDATE
                        """;
                Path output;
                try (PreparedStatement statement = connection.prepareStatement(sql)) {
                    statement.setObject(1, taskId);
                    statement.setObject(2, workerId);
                    try (ResultSet result = statement.executeQuery()) {
                        if (!result.next()) {
                            throw new IllegalArgumentException("Task is no longer assigned to this worker.");
                        }
                        Path outputDirectory = Path.of(result.getString("output_directory")).toAbsolutePath().normalize();
                        Path tempPath = temporaryOutput.toAbsolutePath().normalize();
                        if (!outputDirectory.equals(tempPath.getParent())) {
                            throw new IllegalArgumentException("Temporary output is outside the task workspace.");
                        }
                        output = outputDirectory.resolve("processed.mp4");
                    }
                }

                try {
                    Files.move(temporaryOutput, output,
                            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (java.nio.file.AtomicMoveNotSupportedException exception) {
                    Files.move(temporaryOutput, output, StandardCopyOption.REPLACE_EXISTING);
                }
                connection.commit();
            } catch (SQLException | RuntimeException | IOException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    public void completeTask(UUID workerId, UUID taskId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                String workerSql = "SELECT status FROM worker WHERE worker_id = ? FOR UPDATE";
                try (PreparedStatement statement = connection.prepareStatement(workerSql)) {
                    statement.setObject(1, workerId);
                    try (ResultSet result = statement.executeQuery()) {
                        if (!result.next()) {
                            throw new IllegalArgumentException("Worker is not registered.");
                        }
                        if (!"BUSY".equals(result.getString("status"))) {
                            throw new IllegalArgumentException("Worker has no running task.");
                        }
                    }
                }

                String outputSql = """
                        SELECT output_directory
                        FROM task
                        WHERE task_id = ? AND assigned_worker_id = ? AND status = 'RUNNING'
                        """;
                try (PreparedStatement statement = connection.prepareStatement(outputSql)) {
                    statement.setObject(1, taskId);
                    statement.setObject(2, workerId);
                    try (ResultSet result = statement.executeQuery()) {
                        if (!result.next()) {
                            throw new IllegalArgumentException("Task is not running on this worker.");
                        }
                        java.nio.file.Path output = java.nio.file.Path.of(
                                result.getString("output_directory")).resolve("processed.mp4");
                        if (!java.nio.file.Files.isRegularFile(output) || !java.nio.file.Files.isReadable(output)
                                || java.nio.file.Files.size(output) == 0) {
                            throw new IllegalArgumentException("Processed output is missing or empty.");
                        }
                    } catch (java.io.IOException exception) {
                        throw new IllegalArgumentException("Processed output could not be verified.", exception);
                    }
                }

                String taskSql = """
                        UPDATE task
                        SET status = 'COMPLETED', updated_at = CURRENT_TIMESTAMP
                        WHERE task_id = ? AND assigned_worker_id = ? AND status = 'RUNNING'
                        """;
                try (PreparedStatement statement = connection.prepareStatement(taskSql)) {
                    statement.setObject(1, taskId);
                    statement.setObject(2, workerId);
                    if (statement.executeUpdate() != 1) {
                        throw new IllegalArgumentException("Task is not running on this worker.");
                    }
                }

                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE worker SET status = 'IDLE', last_heartbeat = CURRENT_TIMESTAMP WHERE worker_id = ?")) {
                    statement.setObject(1, workerId);
                    statement.executeUpdate();
                }
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    public void failTask(UUID workerId, UUID taskId) throws SQLException {
        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT status FROM worker WHERE worker_id = ? FOR UPDATE")) {
                    statement.setObject(1, workerId);
                    try (ResultSet result = statement.executeQuery()) {
                        if (!result.next() || !"BUSY".equals(result.getString("status"))) {
                            throw new IllegalArgumentException("Worker has no running task.");
                        }
                    }
                }

                String taskSql = """
                        UPDATE task
                        SET status = CASE WHEN attempt_count >= 3 THEN 'FAILED' ELSE 'QUEUED' END,
                            assigned_worker_id = NULL,
                            updated_at = CURRENT_TIMESTAMP
                        WHERE task_id = ? AND assigned_worker_id = ? AND status = 'RUNNING'
                        """;
                try (PreparedStatement statement = connection.prepareStatement(taskSql)) {
                    statement.setObject(1, taskId);
                    statement.setObject(2, workerId);
                    if (statement.executeUpdate() != 1) {
                        throw new IllegalArgumentException("Task is not running on this worker.");
                    }
                }

                try (PreparedStatement statement = connection.prepareStatement(
                        "UPDATE worker SET status = 'IDLE', last_heartbeat = CURRENT_TIMESTAMP WHERE worker_id = ? AND status = 'BUSY'")) {
                    statement.setObject(1, workerId);
                    if (statement.executeUpdate() != 1) {
                        throw new IllegalArgumentException("Worker is not busy.");
                    }
                }
                connection.commit();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    public int recoverStaleWorkers(int timeoutSeconds) throws SQLException {
        if (timeoutSeconds <= 0) {
            throw new IllegalArgumentException("Heartbeat timeout must be positive.");
        }

        try (Connection connection = DatabaseConnection.getConnection()) {
            connection.setAutoCommit(false);
            try {
                java.util.List<UUID> staleWorkers = new java.util.ArrayList<>();
                String selectSql = """
                        SELECT worker_id
                        FROM worker
                        WHERE status IN ('IDLE', 'BUSY')
                          AND last_heartbeat < CURRENT_TIMESTAMP - (? * INTERVAL '1 second')
                        FOR UPDATE SKIP LOCKED
                        """;
                try (PreparedStatement statement = connection.prepareStatement(selectSql)) {
                    statement.setInt(1, timeoutSeconds);
                    try (ResultSet result = statement.executeQuery()) {
                        while (result.next()) {
                            staleWorkers.add(result.getObject("worker_id", UUID.class));
                        }
                    }
                }

                for (UUID workerId : staleWorkers) {
                    String requeueSql = """
                            UPDATE task
                            SET status = CASE WHEN attempt_count >= 3 THEN 'FAILED' ELSE 'QUEUED' END,
                                assigned_worker_id = NULL, updated_at = CURRENT_TIMESTAMP
                            WHERE status = 'RUNNING' AND assigned_worker_id = ?
                            """;
                    try (PreparedStatement statement = connection.prepareStatement(requeueSql)) {
                        statement.setObject(1, workerId);
                        statement.executeUpdate();
                    }

                    try (PreparedStatement statement = connection.prepareStatement(
                            "UPDATE worker SET status = 'OFFLINE' WHERE worker_id = ?")) {
                        statement.setObject(1, workerId);
                        statement.executeUpdate();
                    }
                }

                connection.commit();
                return staleWorkers.size();
            } catch (SQLException | RuntimeException exception) {
                connection.rollback();
                throw exception;
            }
        }
    }

    public record AssignedTask(UUID taskId, String inputPath, String outputDirectory) {}
}
