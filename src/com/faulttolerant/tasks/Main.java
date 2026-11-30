package com.faulttolerant.tasks;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.SQLException;

public class Main {
    public static void main(String[] args) {
        if (args.length != 2) {
            System.out.println("Usage: java Main <input-file> <tasks-root-directory>");
            return;
        }

        Path inputPath = Paths.get(args[0]);
        Path tasksRoot = Paths.get(args[1]);
        TaskSubmissionService service = new TaskSubmissionService(tasksRoot);
        TaskRepository taskRepository = new TaskRepository();

        try {
            // First stage the input file, then persist its task metadata.
            Task task = service.submitTask(inputPath);
            taskRepository.save(task);

            System.out.println("Task submitted and saved successfully!");
            System.out.println("Task ID: " + task.getTaskId());
            System.out.println("Status: " + task.getStatus());
            System.out.println("Original input: " + task.getOriginalInputPath());
            System.out.println("Copied input: " + task.getInputPath());
            System.out.println("Task workspace: " + task.getWorkspacePath());
        } catch (IOException e) {
            System.err.println("Task submission failed: " + e.getMessage());
        } catch (SQLException | IllegalStateException e) {
            System.err.println("Task was staged, but could not be saved to PostgreSQL: " + e.getMessage());
        }
    }
}
