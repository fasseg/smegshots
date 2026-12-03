package net.objecthunter.smegshots.media;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class Iso6709Test {

    @Test
    void readsDecimalDegrees() {
        assertThat(Iso6709.parse("+48.1372+011.5756/")).contains(new Iso6709.GeoPoint(48.1372, 11.5756));
        assertThat(Iso6709.parse("-33.8688+151.2093/")).contains(new Iso6709.GeoPoint(-33.8688, 151.2093));
        assertThat(Iso6709.parse("+37.7749-122.4194")).contains(new Iso6709.GeoPoint(37.7749, -122.4194));
        assertThat(Iso6709.parse("+48+011/")).contains(new Iso6709.GeoPoint(48.0, 11.0));
    }

    @Test
    void ignoresAltitudeAndReferenceSystem() {
        assertThat(Iso6709.parse("+37.7749-122.4194+010.000/")).contains(new Iso6709.GeoPoint(37.7749, -122.4194));
        assertThat(Iso6709.parse(" +27.5916+086.5640+8850CRSWGS_84/ ")).contains(new Iso6709.GeoPoint(27.5916, 86.5640));
    }

    @Test
    void readsMinutesAndSeconds() {
        final Iso6709.GeoPoint minutes = Iso6709.parse("+4830.0+01130.6/").orElseThrow();
        assertThat(minutes.latitude()).isCloseTo(48.5, within(1e-9));
        assertThat(minutes.longitude()).isCloseTo(11.51, within(1e-9));
        final Iso6709.GeoPoint seconds = Iso6709.parse("-483030.0-0113036/").orElseThrow();
        assertThat(seconds.latitude()).isCloseTo(-(48 + 30 / 60.0 + 30 / 3600.0), within(1e-9));
        assertThat(seconds.longitude()).isCloseTo(-(11 + 30 / 60.0 + 36 / 3600.0), within(1e-9));
    }

    @Test
    void rejectsWhatIsNotAPosition() {
        assertThat(Iso6709.parse(null)).isEmpty();
        assertThat(Iso6709.parse("")).isEmpty();
        assertThat(Iso6709.parse("Munich")).isEmpty();
        assertThat(Iso6709.parse("48.1372 11.5756")).isEmpty();
        assertThat(Iso6709.parse("+48.1372")).isEmpty();
        assertThat(Iso6709.parse("+91.0+011.0/")).isEmpty();
        assertThat(Iso6709.parse("+48.0+181.0/")).isEmpty();
        assertThat(Iso6709.parse("+4861.0+01130.0/")).isEmpty();
        assertThat(Iso6709.parse("+481+011/")).isEmpty();
    }

    @Test
    void zeroZeroMeansNoFix() {
        assertThat(Iso6709.parse("+00.0000+000.0000/")).isEmpty();
        assertThat(Iso6709.parse("+00.0000+000.0001/")).isPresent();
    }
}
