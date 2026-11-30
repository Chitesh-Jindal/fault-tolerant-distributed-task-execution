package com.faulttolerant.tasks;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;

public class Main {
    public static void main(String[] args) {
        if (args.length != 2) {
            System.out.println("Usage: java Main <input-file> <output-directory>");
            return;
        }

        Path inputPath = Paths.get(args[0]);
        Path tasksRoot = Paths.get(args[1]);
        TaskSubmissionService service = new TaskSubmissionService(tasksRoot);

        try {
            Task task = service.submitTask(inputPath);
            System.out.println("Task submitted successfully!");
            System.out.println("Task ID: " + task.getTaskId());
            System.out.println("Status: " + task.getStatus());
            System.out.println("Original input: " + task.getOriginalInputPath());
            System.out.println("Copied input: " + task.getInputPath());
            System.out.println("Workspace: " + task.getWorkspacePath());
        } catch (IOException e) {
            System.err.println("Task submission failed: " + e.getMessage());
        }
    }
}