package fr.xephi.authme.datasource;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;

/**
 * Test for {@link RegisteredNamesFilter}.
 */
class RegisteredNamesFilterTest {

    @Test
    void shouldBypassFilterUntilLoaded() {
        // given
        RegisteredNamesFilter filter = new RegisteredNamesFilter(1000, 0.01);
        filter.enable();

        // when / then
        assertThat(filter.isDefinitelyNotRegistered("bobby"), equalTo(false));
        assertThat(filter.getBypassedLookups(), equalTo(1L));
    }

    @Test
    void shouldAnswerDefinitelyNotRegisteredOnlyForUnknownNames() {
        // given
        RegisteredNamesFilter filter = new RegisteredNamesFilter(1000, 0.0001);
        filter.enable();

        // when
        filter.rebuild(List.of("bobby", "alice"));

        // then
        assertThat(filter.getState(), equalTo(RegisteredNamesFilter.State.READY));
        assertThat(filter.isDefinitelyNotRegistered("bobby"), equalTo(false));
        assertThat(filter.isDefinitelyNotRegistered("alice"), equalTo(false));
        assertThat(filter.isDefinitelyNotRegistered("someone_else"), equalTo(true));
        assertThat(filter.getLastLoadCount(), equalTo(2));
    }

    @Test
    void shouldKeepNamesRegisteredDuringLoadAcrossRebuild() {
        // given
        RegisteredNamesFilter filter = new RegisteredNamesFilter(1000, 0.0001);
        filter.enable();
        filter.put("NewPlayer");

        // when - rebuild with a database snapshot taken before the registration
        filter.rebuild(List.of("bobby"));

        // then
        assertThat(filter.isDefinitelyNotRegistered("newplayer"), equalTo(false));
    }

    @Test
    void shouldBypassFilterAfterFailure() {
        // given
        RegisteredNamesFilter filter = new RegisteredNamesFilter(1000, 0.01);
        filter.enable();
        filter.rebuild(List.of());

        // when
        filter.markFailed();

        // then
        assertThat(filter.getState(), equalTo(RegisteredNamesFilter.State.BYPASS_FAILED));
        assertThat(filter.isDefinitelyNotRegistered("anyone"), equalTo(false));
    }

    @Test
    void shouldStayDisabledWhenMarkedFailed() {
        // given
        RegisteredNamesFilter filter = new RegisteredNamesFilter(1000, 0.01);

        // when
        filter.markFailed();

        // then
        assertThat(filter.getState(), equalTo(RegisteredNamesFilter.State.DISABLED));
    }
}
