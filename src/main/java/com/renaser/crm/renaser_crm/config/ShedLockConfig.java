package com.renaser.crm.renaser_crm.config;

import javax.sql.DataSource;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;

/**
 * ShedLock (tabla {@code crm.shedlock}, V1): una tarea programada con {@code @SchedulerLock} corre en una sola
 * instancia a la vez. Hoy la usa la lectura de Meta de las landings (specs/025).
 */
@Configuration
@EnableSchedulerLock(defaultLockAtMostFor = "PT30M")
public class ShedLockConfig {

    @Bean
    LockProvider lockProvider(DataSource datos) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(datos))
                .withTableName("crm.shedlock")
                .build());
    }
}
