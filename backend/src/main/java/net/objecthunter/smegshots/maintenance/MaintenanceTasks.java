package net.objecthunter.smegshots.maintenance;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;

import net.objecthunter.smegshots.common.Timestamps;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Remembers which one-time maintenance tasks have completed. */
@Component
public class MaintenanceTasks {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public MaintenanceTasks(final JdbcTemplate jdbc, final Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public boolean isDone(final String name) {
        final Integer count = jdbc.queryForObject("select count(*) from maintenance_tasks where name = ?", Integer.class, name);
        return count != null && count > 0;
    }

    public void markDone(final String name) {
        final Instant now = Timestamps.now(clock);
        jdbc.update("insert into maintenance_tasks (name, done_at) values (?, ?) on conflict (name) do nothing",
                name, Timestamp.from(now));
    }

    /** For tests: makes a task run again. */
    public void reset(final String name) {
        jdbc.update("delete from maintenance_tasks where name = ?", name);
    }
}
