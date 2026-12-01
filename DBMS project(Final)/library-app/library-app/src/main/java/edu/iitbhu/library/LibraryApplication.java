package edu.iitbhu.library;

import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@SpringBootApplication
@EnableScheduling
public class LibraryApplication {

    public static void main(String[] args) {
        SpringApplication.run(LibraryApplication.class, args);
    }

    @Component
    static class StartupUrlLogger {
        private final Environment environment;
        private final JdbcTemplate jdbc;

        StartupUrlLogger(Environment environment, JdbcTemplate jdbc) {
            this.environment = environment;
            this.jdbc = jdbc;
        }

        @EventListener(ApplicationReadyEvent.class)
        void logLoginUrl() {
            String port = environment.getProperty("local.server.port",
                environment.getProperty("server.port", "8080"));
            String contextPath = environment.getProperty("server.servlet.context-path", "");
            System.out.println("Library application login: http://localhost:" + port + contextPath + "/login");
            System.out.println("Library application database schema: "
                + jdbc.queryForObject("SELECT DATABASE()", String.class));
        }
    }
}
