package com.faulttolerant.tasks;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import java.util.UUID;

@RestController
@RequestMapping("/api/workers")
public class WorkerController {
    private final WorkerService workerService;

    public WorkerController(WorkerService workerService) {
        this.workerService = workerService;
    }

    @PostMapping("/register")
    public ResponseEntity<Void> register(@RequestBody WorkerRegistrationRequest request) {
        try {
            workerService.register(request.workerId(), request.workerName());
            return ResponseEntity.status(HttpStatus.CREATED).build();
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exception.getMessage());
        } catch (SQLException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Worker registration failed.");
        }
    }

    @PostMapping("/{workerId}/heartbeat")
    public ResponseEntity<Void> heartbeat(@PathVariable UUID workerId) {
        try {
            workerService.heartbeat(workerId);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, exception.getMessage());
        } catch (SQLException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Heartbeat could not be recorded.");
        }
    }

    @GetMapping("/{workerId}/tasks/{taskId}/input")
    public ResponseEntity<Resource> downloadInput(
            @PathVariable UUID workerId, @PathVariable UUID taskId) {
        try {
            Path input = workerService.getAssignedTaskFiles(workerId, taskId).inputPath();
            if (!Files.isRegularFile(input) || !Files.isReadable(input)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task input is unavailable.");
            }
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .body(new FileSystemResource(input));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, exception.getMessage());
        } catch (SQLException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Task input could not be located.");
        }
    }

    @PutMapping(value = "/{workerId}/tasks/{taskId}/output", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<Void> uploadOutput(
            @PathVariable UUID workerId, @PathVariable UUID taskId, HttpServletRequest request) {
        try {
            Path outputDirectory = workerService.getAssignedTaskFiles(workerId, taskId).outputDirectory();
            Files.createDirectories(outputDirectory);
            Path output = outputDirectory.resolve("processed.mp4");
            Path temporaryOutput = outputDirectory.resolve("processed.mp4.uploading-" + UUID.randomUUID());
            try {
                Files.copy(request.getInputStream(), temporaryOutput);
                if (!Files.isRegularFile(temporaryOutput) || Files.size(temporaryOutput) == 0) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Uploaded output is empty.");
                }
                try {
                    Files.move(temporaryOutput, output,
                            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (java.nio.file.AtomicMoveNotSupportedException exception) {
                    Files.move(temporaryOutput, output, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporaryOutput);
            }
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, exception.getMessage());
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Output upload failed.");
        } catch (SQLException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Task output location is unavailable.");
        }
    }

    @PostMapping("/{workerId}/tasks/{taskId}/complete")
    public ResponseEntity<Void> completeTask(
            @PathVariable UUID workerId, @PathVariable UUID taskId) {
        try {
            workerService.completeTask(workerId, taskId);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage());
        } catch (SQLException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Task completion could not be recorded.");
        }
    }

    @PostMapping("/{workerId}/tasks/{taskId}/fail")
    public ResponseEntity<Void> failTask(
            @PathVariable UUID workerId, @PathVariable UUID taskId) {
        try {
            workerService.failTask(workerId, taskId);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage());
        } catch (SQLException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Task failure could not be recorded.");
        }
    }

    @PostMapping("/{workerId}/tasks/next")
    public ResponseEntity<AssignedTaskResponse> nextTask(@PathVariable UUID workerId) {
        try {
            WorkerRepository.AssignedTask task = workerService.getNextTask(workerId);
            if (task == null) {
                return ResponseEntity.noContent().build();
            }
            return ResponseEntity.ok(new AssignedTaskResponse(
                    task.taskId(), java.nio.file.Path.of(task.inputPath()).getFileName().toString()));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, exception.getMessage());
        } catch (SQLException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Task assignment failed.");
        }
    }
}
