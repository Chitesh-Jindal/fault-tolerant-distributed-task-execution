package com.faulttolerant.tasks;

import java.util.UUID;

public record WorkerRegistrationRequest(UUID workerId, String workerName) {}
