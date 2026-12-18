package fr.xephi.authme.settings.properties;

import ch.jalu.configme.Comment;
import ch.jalu.configme.SettingsHolder;
import ch.jalu.configme.properties.Property;

import static ch.jalu.configme.properties.PropertyInitializer.newProperty;

/**
 * Settings for the Bloom filter that accelerates registration-status lookups.
 */
public final class RegistrationLookupSettings implements SettingsHolder {

    @Comment({
        "Accelerate registration-status lookups with a Bloom filter of all registered names.",
        "The filter only answers 'definitely not registered'; all other answers go to the database.",
        "Default: disabled. When disabled, behavior is identical to previous versions."
    })
    public static final Property<Boolean> ENABLED =
        newProperty("DataSource.registrationLookup.enabled", false);

    @Comment({
        "Expected number of registered accounts, used to size the filter.",
        "If the actual count is higher, the false positive rate grows gradually (never unsafe)."
    })
    public static final Property<Integer> EXPECTED_ENTRIES =
        newProperty("DataSource.registrationLookup.expectedEntries", 500_000);

    @Comment("Target false positive rate of the filter (0.01 = 1%). Higher = less memory.")
    public static final Property<Double> FALSE_POSITIVE_RATE =
        newProperty("DataSource.registrationLookup.falsePositiveRate", 0.01);

    @Comment({
        "Interval in minutes to rebuild the filter from the database asynchronously.",
        "Bounds staleness caused by external edits to the database.",
        "0 disables the periodic resync (the filter is still kept up to date",
        "by this plugin's own writes)."
    })
    public static final Property<Integer> RESYNC_MINUTES =
        newProperty("DataSource.registrationLookup.resyncMinutes", 15);

    @Comment({
        "Set to true if anything outside this server writes to the account table",
        "(website registration, another proxy node, other tools sharing the same database).",
        "The filter is then bypassed entirely, because it could miss externally created accounts."
    })
    public static final Property<Boolean> SHARED_DATABASE =
        newProperty("DataSource.registrationLookup.sharedDatabase", false);

    private RegistrationLookupSettings() {
    }

}
