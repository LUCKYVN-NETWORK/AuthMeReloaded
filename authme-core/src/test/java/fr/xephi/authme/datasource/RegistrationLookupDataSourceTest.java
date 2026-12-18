package fr.xephi.authme.datasource;

import fr.xephi.authme.TestHelper;
import fr.xephi.authme.data.auth.PlayerAuth;
import fr.xephi.authme.service.BukkitService;
import fr.xephi.authme.settings.Settings;
import fr.xephi.authme.settings.properties.RegistrationLookupSettings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Test for {@link RegistrationLookupDataSource}.
 */
@ExtendWith(MockitoExtension.class)
class RegistrationLookupDataSourceTest {

    @Mock
    private DataSource source;
    @Mock
    private Settings settings;
    @Mock
    private BukkitService bukkitService;

    @BeforeAll
    static void initLogger() {
        TestHelper.setupLogger();
    }

    @BeforeEach
    void setUpSettings() {
        given(settings.getProperty(RegistrationLookupSettings.EXPECTED_ENTRIES)).willReturn(1000);
        given(settings.getProperty(RegistrationLookupSettings.FALSE_POSITIVE_RATE)).willReturn(0.0001);
    }

    @Test
    void shouldDelegateEverythingWhenDisabled() {
        // given
        given(settings.getProperty(RegistrationLookupSettings.ENABLED)).willReturn(false);
        given(source.isAuthAvailable("Bobby")).willReturn(true);
        RegistrationLookupDataSource dataSource = new RegistrationLookupDataSource(source, settings, bukkitService);

        // when
        boolean result = dataSource.isAuthAvailable("Bobby");

        // then
        assertThat(result, equalTo(true));
        assertThat(dataSource.getFilter().getState(), equalTo(RegisteredNamesFilter.State.DISABLED));
        verify(bukkitService, never()).runTaskAsynchronously(any());
    }

    @Test
    void shouldStayDisabledForSharedDatabase() {
        // given
        given(settings.getProperty(RegistrationLookupSettings.ENABLED)).willReturn(true);
        given(settings.getProperty(RegistrationLookupSettings.SHARED_DATABASE)).willReturn(true);

        // when
        RegistrationLookupDataSource dataSource = new RegistrationLookupDataSource(source, settings, bukkitService);

        // then
        assertThat(dataSource.getFilter().getState(), equalTo(RegisteredNamesFilter.State.DISABLED));
        verify(bukkitService, never()).runTaskAsynchronously(any());
    }

    @Test
    void shouldShortCircuitLookupsForUnregisteredNamesOnceLoaded() {
        // given
        givenFilterEnabledWithSyncLoad();
        given(source.getAllAuths()).willReturn(List.of(PlayerAuth.builder().name("bobby").build()));
        given(source.isAuthAvailable("Bobby")).willReturn(true);
        RegistrationLookupDataSource dataSource = new RegistrationLookupDataSource(source, settings, bukkitService);

        // when / then
        assertThat(dataSource.getFilter().isReady(), equalTo(true));
        assertThat(dataSource.isAuthAvailable("Bobby"), equalTo(true));
        assertThat(dataSource.isAuthAvailable("Stranger"), equalTo(false));
        assertThat(dataSource.getAuth("Stranger"), nullValue());
        assertThat(dataSource.getPassword("Stranger"), nullValue());
        verify(source, never()).isAuthAvailable("Stranger");
        verify(source, never()).getAuth("Stranger");
        verify(source, never()).getPassword("Stranger");
        verify(bukkitService).runTaskTimerAsynchronously(any(), anyLong(), anyLong());
    }

    @Test
    void shouldAddSavedAccountsToFilter() {
        // given
        givenFilterEnabledWithSyncLoad();
        given(source.getAllAuths()).willReturn(List.of());
        RegistrationLookupDataSource dataSource = new RegistrationLookupDataSource(source, settings, bukkitService);
        PlayerAuth auth = PlayerAuth.builder().name("newbie").build();

        // when
        dataSource.saveAuth(auth);

        // then
        verify(source).saveAuth(auth);
        assertThat(dataSource.getFilter().isDefinitelyNotRegistered("newbie"), equalTo(false));
    }

    @Test
    void shouldBypassFilterIfLoadingFails() {
        // given
        givenFilterEnabledWithSyncLoad();
        given(source.getAllAuths()).willThrow(new IllegalStateException("db down"));
        given(source.isAuthAvailable("Stranger")).willReturn(false);

        // when
        RegistrationLookupDataSource dataSource = new RegistrationLookupDataSource(source, settings, bukkitService);

        // then
        assertThat(dataSource.getFilter().getState(), equalTo(RegisteredNamesFilter.State.BYPASS_FAILED));
        dataSource.isAuthAvailable("Stranger");
        verify(source).isAuthAvailable("Stranger");
    }

    private void givenFilterEnabledWithSyncLoad() {
        given(settings.getProperty(RegistrationLookupSettings.ENABLED)).willReturn(true);
        given(settings.getProperty(RegistrationLookupSettings.SHARED_DATABASE)).willReturn(false);
        given(settings.getProperty(RegistrationLookupSettings.RESYNC_MINUTES)).willReturn(15);
        doAnswer(invocation -> {
            ((Runnable) invocation.getArgument(0)).run();
            return null;
        }).when(bukkitService).runTaskAsynchronously(any());
    }
}
