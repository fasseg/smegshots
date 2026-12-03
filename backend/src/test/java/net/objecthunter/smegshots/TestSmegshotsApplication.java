package net.objecthunter.smegshots;

import org.springframework.boot.SpringApplication;

/** Development launcher: the real application on top of a persistent embedded PostgreSQL. Run with {@code mvn spring-boot:test-run}. */
public final class TestSmegshotsApplication {

    private TestSmegshotsApplication() {
    }

    public static void main(final String[] args) {
        SpringApplication.from(SmegshotsApplication::main).with(DevPostgresConfig.class).run(args);
    }
}
