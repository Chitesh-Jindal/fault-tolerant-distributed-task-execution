package com.faulttolerant.tasks;

import java.util.UUID;

public record AssignedTaskResponse(UUID taskId, String inputPath, String outputDirectory) {}
