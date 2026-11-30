package com.faulttolerant.tasks;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.sql.SQLException;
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
                    task.taskId(), task.inputPath(), task.outputDirectory()));
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, exception.getMessage());
        } catch (SQLException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Task assignment failed.");
        }
    }
}
