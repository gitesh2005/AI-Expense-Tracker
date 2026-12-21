package com.gitu.expense_tracker.security;

import com.gitu.expense_tracker.exception.RateLimitExceededException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.MongoTemplate;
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
    private final Window refreshPeers;
    private final Window refreshTotal;
    private final Window loginAccounts;
    private final Window recoveryPeers;
    private final Window recoveryTotal;
    private final Window passwordAccounts;
    private final Window authenticated;
    private final Window ai;
    private final Window bulk;
    private final SharedAuthBudget shared;
    private final Semaphore aiSlots = new Semaphore(4);
    private final Semaphore bulkSlots = new Semaphore(2);

    public ApiRateLimits() {
        this(System::nanoTime);
    }

    @Autowired
    ApiRateLimits(MongoTemplate mongo, @Value("${app.shared-auth-budgets:false}") boolean enabled,
                  @Value("${security.jwt.secret:}") String secret) {
        this(System::nanoTime, enabled ? new SharedAuthBudget(mongo, secret) : null);
    }

    ApiRateLimits(LongSupplier ticks) {
        this(ticks, null);
    }

    private ApiRateLimits(LongSupplier ticks, SharedAuthBudget shared) {
        this.shared = shared;
        loginPeers = new Window(60, MAX_KEYS, ticks);
        registerPeers = new Window(15, MAX_KEYS, ticks);
        loginTotal = new Window(120, 1, ticks);
        registerTotal = new Window(30, 1, ticks);
        refreshPeers = new Window(60, MAX_KEYS, ticks);
        refreshTotal = new Window(120, 1, ticks);
        loginAccounts = new Window(5, MAX_KEYS, ticks);
        recoveryPeers = new Window(6, MAX_KEYS, ticks);
        recoveryTotal = new Window(30, 1, ticks);
        passwordAccounts = new Window(4, MAX_KEYS, ticks);
        authenticated = new Window(100, MAX_KEYS, ticks);
        ai = new Window(10, MAX_KEYS, ticks);
        bulk = new Window(3, MAX_KEYS, ticks);
    }

    void loginPeer(String peer) {
        if (shared != null) {
            shared.take("login-total", INSTANCE, 120);
            shared.take("login-peer", peer, 60);
            return;
        }
        loginPeers.take(peer);
        loginTotal.take(INSTANCE);
    }

    void registrationPeer(String peer) {
        if (shared != null) {
            shared.take("registration-total", INSTANCE, 30);
            shared.take("registration-peer", peer, 15);
            return;
        }
        registerPeers.take(peer);
        registerTotal.take(INSTANCE);
    }

    public void loginAccount(String normalizedEmail) {
        if (shared == null) loginAccounts.take(normalizedEmail);
        else shared.take("login-account", normalizedEmail, 5);
    }

    void recoveryPeer(String peer) {
        if (shared != null) {
            shared.take("recovery-total", INSTANCE, 30);
            shared.take("recovery-peer", peer, 6);
        } else {
            recoveryPeers.take(peer);
            recoveryTotal.take(INSTANCE);
        }
    }

    public void passwordAccount(String account) {
        if (shared != null) shared.take("password-account", account, 4);
        else passwordAccounts.take(account);
    }

    void refreshPeer(String peer) {
        if (shared != null) {
            shared.take("refresh-total", INSTANCE, 120);
            shared.take("refresh-peer", peer, 60);
            return;
        }
        refreshPeers.take(peer);
        refreshTotal.take(INSTANCE);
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
