package com.edgemon.edgemon.common.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@ConditionalOnProperty(name = "edgemon.scheduling.enabled", havingValue = "true")
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
