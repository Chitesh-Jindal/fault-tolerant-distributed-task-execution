package com.faulttolerant.tasks;

public record TaskStatusResponse(String taskId, String status, String inputFile) {}
