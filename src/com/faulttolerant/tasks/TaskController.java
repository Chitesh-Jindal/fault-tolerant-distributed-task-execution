package com.faulttolerant.tasks;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.sql.SQLException;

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
}
