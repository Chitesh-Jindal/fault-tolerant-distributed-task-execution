package com.faulttolerant.tasks;

import org.springframework.stereotype.Service;

import java.sql.SQLException;
import java.util.UUID;

@Service
public class WorkerService {
    private final WorkerRepository workerRepository;

    public WorkerService(WorkerRepository workerRepository) {
        this.workerRepository = workerRepository;
    }

    public void register(UUID workerId, String workerName) throws SQLException {
        if (workerName == null || workerName.isBlank() || workerName.length() > 100) {
            throw new IllegalArgumentException("Worker name must contain 1 to 100 characters.");
        }
        workerRepository.register(workerId, workerName.trim());
    }

    public void heartbeat(UUID workerId) throws SQLException {
        workerRepository.heartbeat(workerId);
    }

    public WorkerRepository.AssignedTask getNextTask(UUID workerId) throws SQLException {
        return workerRepository.claimNextTask(workerId);
    }

    public WorkerRepository.TaskFiles getAssignedTaskFiles(UUID workerId, UUID taskId) throws SQLException {
        return workerRepository.getAssignedTaskFiles(workerId, taskId);
    }

    public void publishOutput(UUID workerId, UUID taskId, java.nio.file.Path temporaryOutput)
            throws SQLException, java.io.IOException {
        workerRepository.publishOutput(workerId, taskId, temporaryOutput);
    }

    public void completeTask(UUID workerId, UUID taskId) throws SQLException {
        workerRepository.completeTask(workerId, taskId);
    }

    public void failTask(UUID workerId, UUID taskId) throws SQLException {
        workerRepository.failTask(workerId, taskId);
    }
}
