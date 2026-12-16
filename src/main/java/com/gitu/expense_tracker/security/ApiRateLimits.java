package com.gitu.expense_tracker.security;

import com.gitu.expense_tracker.exception.RateLimitExceededException;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

@Component
public final class ApiRateLimits {
    private static final int MAX_KEYS = 2048;
    private static final String INSTANCE = "instance";

    private final Window loginPeers;
    private final Window registerPeers;
    private final Window loginTotal;
    private final Window registerTotal;
    private final Window loginAccounts;
    private final Window authenticated;
    private final Window ai;
    private final Window bulk;
    private final Semaphore aiSlots = new Semaphore(4);
    private final Semaphore bulkSlots = new Semaphore(2);

    public ApiRateLimits() {
        this(System::nanoTime);
    }

    ApiRateLimits(LongSupplier ticks) {
        loginPeers = new Window(60, MAX_KEYS, ticks);
        registerPeers = new Window(15, MAX_KEYS, ticks);
        loginTotal = new Window(120, 1, ticks);
        registerTotal = new Window(30, 1, ticks);
        loginAccounts = new Window(5, MAX_KEYS, ticks);
        authenticated = new Window(100, MAX_KEYS, ticks);
        ai = new Window(10, MAX_KEYS, ticks);
        bulk = new Window(3, MAX_KEYS, ticks);
    }

    void loginPeer(String peer) {
        loginPeers.take(peer);
        loginTotal.take(INSTANCE);
    }

    void registrationPeer(String peer) {
        registerPeers.take(peer);
        registerTotal.take(INSTANCE);
    }

    public void loginAccount(String normalizedEmail) {
        loginAccounts.take(normalizedEmail);
    }

    void authenticated(String account) {
        authenticated.take(account);
    }

    Permit ai(String account) {
        ai.take(account);
        return acquire(aiSlots);
    }

    Permit bulk(String account) {
        bulk.take(account);
        return acquire(bulkSlots);
    }

    private Permit acquire(Semaphore slots) {
        if (!slots.tryAcquire()) {
            throw new RateLimitExceededException(2);
        }
        return slots::release;
    }

    interface Permit extends AutoCloseable {
        @Override
        void close();
    }

    static final class Window {
        private static final long MINUTE = TimeUnit.MINUTES.toNanos(1);
        private static final long SECOND = TimeUnit.SECONDS.toNanos(1);
        private final int quota;
        private final int capacity;
        private final LongSupplier ticks;
        private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();

        Window(int quota, int capacity, LongSupplier ticks) {
            this.quota = quota;
            this.capacity = capacity;
            this.ticks = ticks;
        }

        synchronized void take(String key) {
            long now = ticks.getAsLong();
            var iterator = entries.values().iterator();
            while (iterator.hasNext()) {
                if (now - iterator.next().expiresAt < 0) {
                    break;
                }
                iterator.remove();
            }

            Entry entry = entries.get(key);
            if (entry == null) {
                if (entries.size() == capacity) {
                    throw limited(entries.firstEntry().getValue(), now);
                }
                entries.put(key, new Entry(now + MINUTE));
                return;
            }
            if (entry.count >= quota) {
                throw limited(entry, now);
            }
            entry.count++;
        }

        private RateLimitExceededException limited(Entry entry, long now) {
            return new RateLimitExceededException((int) ((entry.expiresAt - now + SECOND - 1) / SECOND));
        }

        private static final class Entry {
            private final long expiresAt;
            private int count = 1;

            private Entry(long expiresAt) {
                this.expiresAt = expiresAt;
            }
        }
    }
}
