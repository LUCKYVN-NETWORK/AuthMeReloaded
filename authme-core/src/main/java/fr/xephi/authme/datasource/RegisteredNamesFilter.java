package fr.xephi.authme.datasource;

import com.google.common.hash.BloomFilter;
import com.google.common.hash.Funnels;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Bloom filter of all registered (lowercase) player names. It can only answer
 * "definitely not registered"; every other answer must be confirmed by the database.
 * <p>
 * Until the filter has been fully loaded (or if loading failed), all lookups bypass it.
 */
public final class RegisteredNamesFilter {

    /** Lifecycle state of the filter. */
    public enum State {
        /** Feature disabled: the filter is never consulted. */
        DISABLED,
        /** Enabled but still loading: lookups bypass the filter. */
        BYPASS_LOADING,
        /** Loaded: lookups use the filter. */
        READY,
        /** Loading failed: lookups bypass the filter. */
        BYPASS_FAILED
    }

    private final long expectedEntries;
    private final double falsePositiveRate;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    /** Names registered through this plugin, re-applied on every rebuild so none are lost to a race. */
    private final Set<String> registeredNames = ConcurrentHashMap.newKeySet();

    private final AtomicLong filterNegatives = new AtomicLong();
    private final AtomicLong filterPositives = new AtomicLong();
    private final AtomicLong bypassedLookups = new AtomicLong();
    private final AtomicInteger rebuilds = new AtomicInteger();

    private volatile State state = State.DISABLED;
    private BloomFilter<String> filter;
    private volatile int lastLoadCount;
    private volatile long lastLoadMillis;

    public RegisteredNamesFilter(long expectedEntries, double falsePositiveRate) {
        this.expectedEntries = expectedEntries;
        this.falsePositiveRate = falsePositiveRate;
        this.filter = createFilter(expectedEntries);
    }

    public long getExpectedEntries() {
        return expectedEntries;
    }

    public double getFalsePositiveRate() {
        return falsePositiveRate;
    }

    public State getState() {
        return state;
    }

    public boolean isReady() {
        return state == State.READY;
    }

    public void enable() {
        state = State.BYPASS_LOADING;
    }

    public void disable() {
        state = State.DISABLED;
    }

    public void markFailed() {
        if (state != State.DISABLED) {
            state = State.BYPASS_FAILED;
        }
    }

    /**
     * @param name the lowercase player name
     * @return true only if the name is certainly not registered; false if unknown or the filter is not ready
     */
    public boolean isDefinitelyNotRegistered(String name) {
        if (!isReady()) {
            bypassedLookups.incrementAndGet();
            return false;
        }
        boolean absent;
        lock.readLock().lock();
        try {
            absent = !filter.mightContain(name);
        } finally {
            lock.readLock().unlock();
        }
        if (absent) {
            filterNegatives.incrementAndGet();
        } else {
            filterPositives.incrementAndGet();
        }
        return absent;
    }

    /**
     * Adds a newly registered name to the filter.
     *
     * @param name the player name (any case)
     */
    public void put(String name) {
        String lowercase = name.toLowerCase(Locale.ROOT);
        registeredNames.add(lowercase);
        lock.writeLock().lock();
        try {
            filter.put(lowercase);
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Replaces the filter with a fresh one built from the given names and marks it as ready.
     *
     * @param databaseNames all lowercase names currently in the database
     */
    public void rebuild(Collection<String> databaseNames) {
        long start = System.currentTimeMillis();
        long size = Math.max(expectedEntries, databaseNames.size() + databaseNames.size() / 10);
        BloomFilter<String> fresh = createFilter(size);
        databaseNames.forEach(fresh::put);
        registeredNames.forEach(fresh::put);

        lock.writeLock().lock();
        try {
            filter = fresh;
        } finally {
            lock.writeLock().unlock();
        }

        lastLoadCount = databaseNames.size();
        lastLoadMillis = System.currentTimeMillis() - start;
        rebuilds.incrementAndGet();
        state = State.READY;
    }

    private BloomFilter<String> createFilter(long expectedInsertions) {
        return BloomFilter.create(Funnels.stringFunnel(StandardCharsets.UTF_8), expectedInsertions, falsePositiveRate);
    }

    public long getFilterNegatives() {
        return filterNegatives.get();
    }

    public long getFilterPositives() {
        return filterPositives.get();
    }

    public long getBypassedLookups() {
        return bypassedLookups.get();
    }

    public int getRebuilds() {
        return rebuilds.get();
    }

    public int getLastLoadCount() {
        return lastLoadCount;
    }

    public long getLastLoadMillis() {
        return lastLoadMillis;
    }

    public long getRegisteredNamesCount() {
        return registeredNames.size();
    }
}
