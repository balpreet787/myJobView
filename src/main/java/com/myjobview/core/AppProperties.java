package com.myjobview.core;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "myjobview")
public record AppProperties(
        String resumePath,
        String profilePath,
        String refreshCron,
        int rediscoverAfterDays,
        int concurrency,
        boolean embeddingsEnabled,
        boolean bootstrapOnStart,
        boolean browserEnabled,
        int browserPages,
        String robotsExceptions) {
}
