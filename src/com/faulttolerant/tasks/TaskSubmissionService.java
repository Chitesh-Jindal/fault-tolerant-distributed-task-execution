package com.faulttolerant.tasks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

public class TaskSubmissionService {
    private final Path tasksRoot;

    public TaskSubmissionService(Path tasksRoot) {
        this.tasksRoot = tasksRoot;
    }

    public Task submitTask(Path inputPath) throws IOException {
        Path originalInputPath = inputPath.toAbsolutePath().normalize();

        if (!Files.exists(originalInputPath)) {
            throw new IOException("Input file does not exist: " + originalInputPath);
        }
        if (!Files.isRegularFile(originalInputPath)) {
            throw new IOException("Input path is not a regular file: " + originalInputPath);
        }
        if (!Files.isReadable(originalInputPath)) {
            throw new IOException("Input file is not readable: " + originalInputPath);
        }

        String taskId = UUID.randomUUID().toString();
        Path workspacePath = tasksRoot.resolve(taskId);
        Files.createDirectories(workspacePath);

        Path copiedInputPath = workspacePath.resolve(originalInputPath.getFileName());
        Files.copy(originalInputPath, copiedInputPath);

        return new Task(taskId, originalInputPath, copiedInputPath,
                workspacePath, TaskStatus.ACCEPTED);
    }
}