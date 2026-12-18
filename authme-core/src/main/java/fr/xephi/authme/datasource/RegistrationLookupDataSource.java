package fr.xephi.authme.datasource;

import ch.jalu.datasourcecolumns.data.DataSourceValue;
import fr.xephi.authme.ConsoleLogger;
import fr.xephi.authme.data.auth.PlayerAuth;
import fr.xephi.authme.output.ConsoleLoggerFactory;
import fr.xephi.authme.security.crypts.HashedPassword;
import fr.xephi.authme.service.BukkitService;
import fr.xephi.authme.service.CancellableTask;
import fr.xephi.authme.settings.Settings;
import fr.xephi.authme.settings.properties.RegistrationLookupSettings;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Data source wrapper that short-circuits registration lookups for names that are
 * definitely not registered, using a {@link RegisteredNamesFilter} (Bloom filter).
 * All other calls are delegated unchanged.
 */
public class RegistrationLookupDataSource implements DataSource {

    private static final int TICKS_PER_MINUTE = 20 * 60;

    private final ConsoleLogger logger = ConsoleLoggerFactory.get(RegistrationLookupDataSource.class);
    private final DataSource source;
    private final Settings settings;
    private final BukkitService bukkitService;
    private RegisteredNamesFilter filter;
    private CancellableTask resyncTask;

    public RegistrationLookupDataSource(DataSource source, Settings settings, BukkitService bukkitService) {
        this.source = source;
        this.settings = settings;
        this.bukkitService = bukkitService;
        this.filter = new RegisteredNamesFilter(
            settings.getProperty(RegistrationLookupSettings.EXPECTED_ENTRIES),
            settings.getProperty(RegistrationLookupSettings.FALSE_POSITIVE_RATE));
        applySettings();
    }

    private void applySettings() {
        cancelResyncTask();

        long newExpectedEntries = settings.getProperty(RegistrationLookupSettings.EXPECTED_ENTRIES);
        double newFalsePositiveRate = settings.getProperty(RegistrationLookupSettings.FALSE_POSITIVE_RATE);
        if (filter.getExpectedEntries() != newExpectedEntries
            || Double.compare(filter.getFalsePositiveRate(), newFalsePositiveRate) != 0) {
            logger.info("Registration lookup filter parameters changed (expectedEntries: "
                + filter.getExpectedEntries() + " -> " + newExpectedEntries + ", falsePositiveRate: "
                + filter.getFalsePositiveRate() + " -> " + newFalsePositiveRate + "); creating new filter.");
            filter = new RegisteredNamesFilter(newExpectedEntries, newFalsePositiveRate);
        }

        if (!settings.getProperty(RegistrationLookupSettings.ENABLED)) {
            filter.disable();
            return;
        }
        if (settings.getProperty(RegistrationLookupSettings.SHARED_DATABASE)) {
            filter.disable();
            logger.warning("registrationLookup is disabled because sharedDatabase is set: "
                + "external writers would make the filter miss accounts.");
            return;
        }

        filter.enable();
        startAsyncLoad();
        int resyncMinutes = settings.getProperty(RegistrationLookupSettings.RESYNC_MINUTES);
        if (resyncMinutes > 0) {
            long period = (long) resyncMinutes * TICKS_PER_MINUTE;
            resyncTask = bukkitService.runTaskTimerAsynchronously(this::loadFilter, period, period);
        }
    }

    private void startAsyncLoad() {
        bukkitService.runTaskAsynchronously(this::loadFilter);
    }

    private void loadFilter() {
        try {
            List<String> names = source.getAllAuths().stream()
                .map(auth -> auth.getNickname().toLowerCase(Locale.ROOT))
                .distinct()
                .collect(Collectors.toList());
            filter.rebuild(names);
            logger.info("Registration lookup filter ready: " + filter.getLastLoadCount() + " accounts loaded in "
                + filter.getLastLoadMillis() + " ms (rebuilds: " + filter.getRebuilds()
                + ", negatives: " + filter.getFilterNegatives() + ", positives: " + filter.getFilterPositives()
                + ", bypassed: " + filter.getBypassedLookups() + ")");
        } catch (Exception e) {
            filter.markFailed();
            logger.logException("Could not load registration lookup filter; bypassing it:", e);
        }
    }

    private void cancelResyncTask() {
        if (resyncTask != null) {
            resyncTask.cancel();
            resyncTask = null;
        }
    }

    RegisteredNamesFilter getFilter() {
        return filter;
    }

    // --- Filtered lookups ---

    @Override
    public boolean isAuthAvailable(String user) {
        if (filter.isDefinitelyNotRegistered(user.toLowerCase(Locale.ROOT))) {
            return false;
        }
        return source.isAuthAvailable(user);
    }

    @Override
    public PlayerAuth getAuth(String user) {
        if (filter.isDefinitelyNotRegistered(user.toLowerCase(Locale.ROOT))) {
            return null;
        }
        return source.getAuth(user);
    }

    @Override
    public HashedPassword getPassword(String user) {
        if (filter.isDefinitelyNotRegistered(user.toLowerCase(Locale.ROOT))) {
            return null;
        }
        return source.getPassword(user);
    }

    @Override
    public boolean saveAuth(PlayerAuth auth) {
        if (filter.getState() != RegisteredNamesFilter.State.DISABLED) {
            filter.put(auth.getNickname());
        }
        return source.saveAuth(auth);
    }

    @Override
    public void reload() {
        source.reload();
        applySettings();
    }

    @Override
    public void closeConnection() {
        cancelResyncTask();
        source.closeConnection();
    }

    // --- Pure delegation ---

    @Override
    public boolean isCached() {
        return source.isCached();
    }

    @Override
    public boolean updateSession(PlayerAuth auth) {
        return source.updateSession(auth);
    }

    @Override
    public boolean updatePassword(PlayerAuth auth) {
        return source.updatePassword(auth);
    }

    @Override
    public boolean updatePassword(String user, HashedPassword password) {
        return source.updatePassword(user, password);
    }

    @Override
    public Set<String> getRecordsToPurge(long until) {
        return source.getRecordsToPurge(until);
    }

    @Override
    public void purgeRecords(Collection<String> toPurge) {
        source.purgeRecords(toPurge);
    }

    @Override
    public boolean removeAuth(String user) {
        return source.removeAuth(user);
    }

    @Override
    public boolean updateQuitLoc(PlayerAuth auth) {
        return source.updateQuitLoc(auth);
    }

    @Override
    public List<String> getAllAuthsByIp(String ip) {
        return source.getAllAuthsByIp(ip);
    }

    @Override
    public int countAuthsByEmail(String email) {
        return source.countAuthsByEmail(email);
    }

    @Override
    public boolean updateEmail(PlayerAuth auth) {
        return source.updateEmail(auth);
    }

    @Override
    public DataSourceType getType() {
        return source.getType();
    }

    @Override
    public boolean isLogged(String user) {
        return source.isLogged(user);
    }

    @Override
    public void setLogged(String user) {
        source.setLogged(user);
    }

    @Override
    public void setUnlogged(String user) {
        source.setUnlogged(user);
    }

    @Override
    public boolean hasSession(String user) {
        return source.hasSession(user);
    }

    @Override
    public void grantSession(String user) {
        source.grantSession(user);
    }

    @Override
    public void revokeSession(String user) {
        source.revokeSession(user);
    }

    @Override
    public void purgeLogged() {
        source.purgeLogged();
    }

    @Override
    public List<String> getLoggedPlayersWithEmptyMail() {
        return source.getLoggedPlayersWithEmptyMail();
    }

    @Override
    public int getAccountsRegistered() {
        return source.getAccountsRegistered();
    }

    @Override
    public boolean updateRealName(String user, String realName) {
        return source.updateRealName(user, realName);
    }

    @Override
    public DataSourceValue<String> getEmail(String user) {
        return source.getEmail(user);
    }

    @Override
    public List<PlayerAuth> getAllAuths() {
        return source.getAllAuths();
    }

    @Override
    public List<PlayerAuth> getRecentlyLoggedInPlayers() {
        return source.getRecentlyLoggedInPlayers();
    }

    @Override
    public boolean setTotpKey(String user, String totpKey) {
        return source.setTotpKey(user, totpKey);
    }

    @Override
    public boolean updatePremiumUuid(PlayerAuth auth) {
        return source.updatePremiumUuid(auth);
    }

    @Override
    public List<String> getPremiumUsernames() {
        return source.getPremiumUsernames();
    }

    @Override
    public void invalidateCache(String playerName) {
        source.invalidateCache(playerName);
    }

    @Override
    public void refreshCache(String playerName) {
        source.refreshCache(playerName);
    }
}
