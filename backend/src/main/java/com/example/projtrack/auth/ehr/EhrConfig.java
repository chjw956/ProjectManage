package com.example.projtrack.auth.ehr;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(EhrProperties.class)
public class EhrConfig {}
