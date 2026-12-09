package com.workshop.loanservice.service;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Runs the legacy → modern data migration at startup when {@code migration.enabled=true}.
 */
@Component
@ConditionalOnProperty(name = "migration.enabled", havingValue = "true")
public class DataMigrationRunner implements ApplicationRunner {

    private final DataMigrationService migrationService;

    public DataMigrationRunner(DataMigrationService migrationService) {
        this.migrationService = migrationService;
    }

    @Override
    public void run(ApplicationArguments args) {
        migrationService.migrate();
    }
}
