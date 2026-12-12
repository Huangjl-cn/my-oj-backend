package com.hjl.oj.cleanup;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(DataCleanupProperties.class)
public class DataCleanupConfig {
}
