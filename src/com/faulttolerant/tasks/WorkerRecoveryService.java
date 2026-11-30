package com.faulttolerant.tasks;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.SQLException;

@Component
public class WorkerRecoveryService {
    private final WorkerRepository workerRepository;
    private final int heartbeatTimeoutSeconds;

    public WorkerRecoveryService(
            WorkerRepository workerRepository,
            @Value("${workers.heartbeat-timeout-seconds:30}") int heartbeatTimeoutSeconds) {
        this.workerRepository = workerRepository;
        this.heartbeatTimeoutSeconds = heartbeatTimeoutSeconds;
    }

    @Scheduled(fixedDelayString = "${workers.recovery-interval-ms:5000}")
    public void checkForFailedWorkers() {
        try {
            int recovered = workerRepository.recoverStaleWorkers(heartbeatTimeoutSeconds);
            if (recovered > 0) {
                System.out.println("Marked " + recovered + " stale worker(s) offline and requeued their running tasks.");
            }
        } catch (SQLException exception) {
            System.err.println("Worker recovery check failed: " + exception.getMessage());
        }
    }

    public int recoverNow() throws SQLException {
        return workerRepository.recoverStaleWorkers(heartbeatTimeoutSeconds);
    }
}
