package com.hrmworkforce.backend.modules.face.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(FaceProperties.class)
public class FaceConfig {
}
