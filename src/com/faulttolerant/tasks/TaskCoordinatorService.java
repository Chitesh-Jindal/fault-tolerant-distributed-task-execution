package com.faulttolerant.tasks;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.stream.Stream;

@Service
public class TaskCoordinatorService {
    private final TaskSubmissionService submissionService;
    private final TaskRepository taskRepository;

    public TaskCoordinatorService(
            TaskRepository taskRepository,
            @Value("${tasks.root:output/tasks}") String tasksRoot) {
        this.taskRepository = taskRepository;
        this.submissionService = new TaskSubmissionService(
                Path.of(tasksRoot).toAbsolutePath().normalize());
    }

    public Task submit(MultipartFile file) throws IOException, SQLException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("An input file is required.");
        }

        String originalName = file.getOriginalFilename();
        if (originalName == null || originalName.isBlank()) {
            throw new IllegalArgumentException("The uploaded file must have a filename.");
        }

        String safeName = Path.of(originalName.replace("\\", "/"))
                .getFileName().toString();
        if (safeName.isBlank() || safeName.equals(".") || safeName.equals("..")) {
            throw new IllegalArgumentException("Invalid input filename.");
        }

        Path temporaryDirectory = Files.createTempDirectory("task-upload-");
        Path temporaryInput = temporaryDirectory.resolve(safeName);

        try {
            file.transferTo(temporaryInput);
            Task stagedTask = submissionService.submitTask(temporaryInput);
            stagedTask.setStatus(TaskStatus.QUEUED);

            // The client-side source path is unknown to the coordinator; retain its filename as metadata.
            Task task = new Task(
                    stagedTask.getTaskId(),
                    Path.of(safeName),
                    stagedTask.getInputPath(),
                    stagedTask.getWorkspacePath(),
                    stagedTask.getStatus()
            );

            try {
                taskRepository.save(task);
            } catch (SQLException | RuntimeException exception) {
                deleteDirectory(task.getWorkspacePath());
                throw exception;
            }
            return task;
        } finally {
            deleteDirectory(temporaryDirectory);
        }
    }

    public TaskRepository.TaskDetails getTask(java.util.UUID taskId) throws SQLException {
        return taskRepository.findById(taskId);
    }

    private void deleteDirectory(Path directory) throws IOException {
        if (!Files.exists(directory)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }
}
