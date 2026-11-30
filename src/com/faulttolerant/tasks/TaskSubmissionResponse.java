package com.faulttolerant.tasks;

public record TaskSubmissionResponse(
        String taskId,
        String status,
        String inputFile
) {
}
