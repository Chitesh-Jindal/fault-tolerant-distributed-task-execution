package com.faulttolerant.tasks;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/** Creates PostgreSQL connections using environment-based credentials. */
public final class DatabaseConnection {
    private DatabaseConnection() {
    }

    public static Connection getConnection() throws SQLException {
        String url = System.getenv().getOrDefault(
                "DB_URL",
                "jdbc:postgresql://localhost:5432/distributed_tasks"
        );
        String user = System.getenv("DB_USER");
        String password = System.getenv("DB_PASSWORD");

        if (user == null || user.isBlank()) {
            throw new IllegalStateException("DB_USER environment variable is not configured.");
        }
        if (password == null) {
            throw new IllegalStateException("DB_PASSWORD environment variable is not configured.");
        }

        return DriverManager.getConnection(url, user, password);
    }

    public static void main(String[] args) {
        try (Connection connection = getConnection()) {
            System.out.println("Database connected successfully!");
            System.out.println("Connected to: " + connection.getMetaData().getURL());
        } catch (SQLException | IllegalStateException e) {
            System.err.println("Database connection failed: " + e.getMessage());
            System.exit(1);
        }
    }
}