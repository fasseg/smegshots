package net.objecthunter.smegshots.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import net.objecthunter.smegshots.config.SmegshotsProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LoginThrottleTest {

    private static final Duration WINDOW = Duration.ofMinutes(15);

    private final MovableClock clock = new MovableClock();
    private final LoginThrottle throttle = new LoginThrottle(
            SmegshotsProperties.builder().auth(new SmegshotsProperties.Auth(Duration.ofDays(90), 3, WINDOW)).build(), clock);

    @Test
    void blocksAfterTheLimitUntilTheFailuresAgeOut() {
        fail("anna", "10.0.0.1", 2);
        assertThat(throttle.blockedFor("anna", "10.0.0.1")).isEmpty();
        clock.advance(Duration.ofMinutes(1));
        fail("anna", "10.0.0.1", 1);

        assertThat(throttle.blockedFor("anna", "10.0.0.1")).contains(Duration.ofMinutes(14));
        assertThat(throttle.blockedFor("ANNA ", "10.0.0.1")).isPresent();
        clock.advance(Duration.ofMinutes(14));
        assertThat(throttle.blockedFor("anna", "10.0.0.1")).isEmpty();
    }

    @Test
    void otherNamesAndAddressesAreNotAffected() {
        fail("anna", "10.0.0.1", 3);
        assertThat(throttle.blockedFor("bert", "10.0.0.1")).isEmpty();
        assertThat(throttle.blockedFor("anna", "10.0.0.2")).isEmpty();
    }

    @Test
    void aNameGuessedFromManyAddressesIsBlockedEverywhere() {
        for (int i = 0; i < 3 * LoginThrottle.NAME_ONLY_FACTOR; i++) {
            throttle.failed("anna", "10.0.1." + i);
        }
        assertThat(throttle.blockedFor("anna", "192.168.1.1")).isPresent();
        assertThat(throttle.blockedFor("bert", "192.168.1.1")).isEmpty();
    }

    @Test
    void aSuccessClearsTheCountOfThatAddress() {
        fail("anna", "10.0.0.1", 2);
        throttle.succeeded("anna", "10.0.0.1");
        fail("anna", "10.0.0.1", 2);
        assertThat(throttle.blockedFor("anna", "10.0.0.1")).isEmpty();
    }

    private void fail(final String username, final String address, final int times) {
        for (int i = 0; i < times; i++) {
            throttle.failed(username, address);
        }
    }

    private static final class MovableClock extends Clock {

        private Instant now = Instant.parse("2026-12-02T12:00:00Z");

        void advance(final Duration by) {
            now = now.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(final ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
