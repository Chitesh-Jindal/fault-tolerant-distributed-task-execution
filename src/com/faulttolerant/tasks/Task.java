package com.faulttolerant.tasks;

import java.nio.file.Path;

public class Task {
    private final String taskId;
    private final Path originalInputPath;
    private final Path inputPath;
    private final Path workspacePath;
    private TaskStatus status;

    public Task(String taskId, Path originalInputPath, Path inputPath,
                Path workspacePath, TaskStatus status) {
        this.taskId = taskId;
        this.originalInputPath = originalInputPath;
        this.inputPath = inputPath;
        this.workspacePath = workspacePath;
        this.status = status;
    }

    public String getTaskId() { return taskId; }
    public Path getOriginalInputPath() { return originalInputPath; }
    public Path getInputPath() { return inputPath; }
    public Path getWorkspacePath() { return workspacePath; }
    public TaskStatus getStatus() { return status; }
    public void setStatus(TaskStatus status) { this.status = status; }
}