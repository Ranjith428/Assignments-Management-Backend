package com.example.lms.config;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Due date is now optional; ddl-auto=update never drops an old NOT NULL, so do it here (safe to repeat). */
@Component
@RequiredArgsConstructor
public class AssignmentSchemaFixer implements ApplicationRunner {
    private final JdbcTemplate jdbc;

    @Override
    public void run(ApplicationArguments args) {
        jdbc.execute("ALTER TABLE assignments ALTER COLUMN due_at DROP NOT NULL");
    }
}
