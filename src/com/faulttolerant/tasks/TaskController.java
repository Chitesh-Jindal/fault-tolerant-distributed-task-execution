package com.faulttolerant.tasks;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.sql.SQLException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {
    private final TaskCoordinatorService coordinatorService;

    public TaskController(TaskCoordinatorService coordinatorService) {
        this.coordinatorService = coordinatorService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<TaskSubmissionResponse> submitTask(
            @RequestParam("file") MultipartFile file) throws IOException {
        try {
            Task task = coordinatorService.submit(file);
            TaskSubmissionResponse response = new TaskSubmissionResponse(
                    task.getTaskId(),
                    task.getStatus().name(),
                    task.getInputPath().getFileName().toString()
            );
            return ResponseEntity.status(HttpStatus.CREATED).body(response);
        } catch (IllegalArgumentException exception) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.BAD_REQUEST, exception.getMessage(), exception);
        } catch (SQLException exception) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Task metadata could not be saved. Please retry.",
                    exception);
        }
    }
    @GetMapping("/{taskId}")
    public ResponseEntity<TaskStatusResponse> getTaskStatus(@PathVariable java.util.UUID taskId) {
        try {
            TaskRepository.TaskDetails task = coordinatorService.getTask(taskId);
            if (task == null) {
                throw new org.springframework.web.server.ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Task not found.");
            }
            return ResponseEntity.ok(new TaskStatusResponse(
                    task.taskId().toString(), task.status(), task.inputFile()));
        } catch (SQLException exception) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "Task status is temporarily unavailable.", exception);
        }
    }

    @GetMapping("/{taskId}/result")
    public ResponseEntity<Resource> downloadResult(@PathVariable java.util.UUID taskId) {
        try {
            TaskRepository.TaskDetails task = coordinatorService.getTask(taskId);
            if (task == null) {
                throw new org.springframework.web.server.ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Task not found.");
            }
            if (!"COMPLETED".equals(task.status())) {
                throw new org.springframework.web.server.ResponseStatusException(
                        HttpStatus.CONFLICT, "Task has not completed successfully.");
            }
            Path output = task.outputDirectory().resolve("processed.mp4");
            if (!Files.isRegularFile(output) || !Files.isReadable(output) || Files.size(output) == 0) {
                throw new org.springframework.web.server.ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Completed output is unavailable.");
            }
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("video/mp4"))
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=processed.mp4")
                    .body(new FileSystemResource(output));
        } catch (SQLException exception) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "Task result is temporarily unavailable.", exception);
        } catch (IOException exception) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR, "Task result could not be read.", exception);
        }
    }
}
