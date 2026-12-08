package com.glucopilot.file;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 文件模块配置装配。
 */
@Configuration
@EnableConfigurationProperties(FileProperties.class)
public class FileConfig {
}
