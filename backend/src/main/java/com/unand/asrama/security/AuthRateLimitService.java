package com.unand.asrama.security;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Layanan rate limiting in-memory berbasis sliding window untuk melindungi endpoint autentikasi publik:
 * - POST /api/auth/login (3 bucket: per IP, per IP+identifier, dan global per identifier lintas IP)
 * - POST /api/auth/forgot-password (2 bucket: per IP dan per email)
 * - POST /api/auth/reset-password (2 bucket: per IP dan per fingerprint token)
 *
 * Jaminan keamanan & konkurensi:
 * - Urutan perolehan lock deterministik berdasarkan key terurut untuk mencegah deadlock pada 1–3 bucket.
 * - Verifikasi kepemilikan bucket (!removed && buckets.get(key) == bucket) di dalam critical section
 *   mencegah race condition orphaned bucket saat cleanup/reset berjalan paralel.
 * - Hard cap kapasitas map (maxTrackedBuckets) bersifat fail-closed tanpa menghapus bucket aktif,
 *   serta cleanup di-throttle berbasis waktu (cleanupIntervalSeconds) untuk mencegah CPU spike / memory exhaustion.
 * - Identifier, email, dan token dinormalisasi (Locale.ROOT) dan di-hash SHA-256 sebelum dijadikan key memori;
 *   tidak pernah menyimpan atau mencatat nilai mentah ke log.
 */
@Service
public class AuthRateLimitService {

    private final ConcurrentHashMap<String, WindowBucket> buckets = new ConcurrentHashMap<>();
    private final AtomicInteger trackedBucketCount = new AtomicInteger(0);
    private final AtomicLong lastCleanupMs = new AtomicLong(0L);

    private Clock clock = Clock.systemUTC();

    @Value("${app.security.rate-limit.window-seconds:900}")
    private long windowSeconds = 900L;

    @Value("${app.security.rate-limit.login.max-per-account:5}")
    private int loginMaxPerAccount = 5;

    @Value("${app.security.rate-limit.login.max-per-identifier-global:10}")
    private int loginMaxPerIdentifierGlobal = 10;

    @Value("${app.security.rate-limit.login.max-per-ip:20}")
    private int loginMaxPerIp = 20;

    @Value("${app.security.rate-limit.forgot.max-per-email:3}")
    private int forgotMaxPerEmail = 3;

    @Value("${app.security.rate-limit.forgot.max-per-ip:5}")
    private int forgotMaxPerIp = 5;

    @Value("${app.security.rate-limit.reset.max-per-token:5}")
    private int resetMaxPerToken = 5;

    @Value("${app.security.rate-limit.reset.max-per-ip:10}")
    private int resetMaxPerIp = 10;

    @Value("${app.security.rate-limit.max-buckets:10000}")
    private int maxTrackedBuckets = 10_000;

    @Value("${app.security.rate-limit.cleanup-interval-seconds:30}")
    private long cleanupIntervalSeconds = 30L;

    @PostConstruct
    public void validateConfiguration() {
        requirePositive("app.security.rate-limit.window-seconds", windowSeconds);
        requirePositive("app.security.rate-limit.login.max-per-account", loginMaxPerAccount);
        requirePositive("app.security.rate-limit.login.max-per-identifier-global", loginMaxPerIdentifierGlobal);
        requirePositive("app.security.rate-limit.login.max-per-ip", loginMaxPerIp);
        requirePositive("app.security.rate-limit.forgot.max-per-email", forgotMaxPerEmail);
        requirePositive("app.security.rate-limit.forgot.max-per-ip", forgotMaxPerIp);
        requirePositive("app.security.rate-limit.reset.max-per-token", resetMaxPerToken);
        requirePositive("app.security.rate-limit.reset.max-per-ip", resetMaxPerIp);
        requirePositive("app.security.rate-limit.max-buckets", maxTrackedBuckets);
        requirePositive("app.security.rate-limit.cleanup-interval-seconds", cleanupIntervalSeconds);
    }

    private void requirePositive(String propertyName, long value) {
        if (value <= 0L) {
            throw new IllegalStateException(
                    "Konfigurasi rate limit '" + propertyName + "' harus bernilai positif (> 0), ditemukan: " + value
            );
        }
    }

    public static final class RateLimitDecision {
        private final boolean allowed;
        private final long retryAfterSeconds;

        private RateLimitDecision(boolean allowed, long retryAfterSeconds) {
            this.allowed = allowed;
            this.retryAfterSeconds = retryAfterSeconds;
        }

        public static RateLimitDecision allow() {
            return new RateLimitDecision(true, 0L);
        }

        public static RateLimitDecision block(long retryAfterSeconds) {
            return new RateLimitDecision(false, Math.max(1L, retryAfterSeconds));
        }

        public boolean isAllowed() {
            return allowed;
        }

        public long getRetryAfterSeconds() {
            return retryAfterSeconds;
        }
    }

    private static final class BucketRule {
        private final String key;
        private final int maxRequests;

        private BucketRule(String key, int maxRequests) {
            this.key = key;
            this.maxRequests = maxRequests;
        }
    }

    private static final class WindowBucket {
        private final Deque<Long> timestampsMs = new ArrayDeque<>();
        private volatile long lastUpdatedMs = 0L;
        private volatile boolean removed = false;
    }

    private static final class AllocationResult {
        private final WindowBucket bucket;
        private final boolean createdNew;

        private AllocationResult(WindowBucket bucket, boolean createdNew) {
            this.bucket = bucket;
            this.createdNew = createdNew;
        }
    }

    private static final class AllocatedBucket {
        private final String key;
        private final WindowBucket bucket;

        private AllocatedBucket(String key, WindowBucket bucket) {
            this.key = key;
            this.bucket = bucket;
        }
    }

    void setClock(Clock clock) {
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.lastCleanupMs.set(0L);
    }

    int getTrackedBucketCount() {
        return buckets.size();
    }

    int getTrackedBucketCounterForTest() {
        return trackedBucketCount.get();
    }

    void forceCleanupForTest() {
        cleanupExpiredBuckets(clock.millis());
    }

    public RateLimitDecision checkAndConsumeLogin(String clientIp, String identifier) {
        String safeIp = normalizeKeyPart(clientIp, "unknown-ip");
        String safeId = normalizeKeyPart(identifier, "");

        String ipKey = "login:ip:" + safeIp;
        if (safeId.isEmpty()) {
            return consumeBuckets(List.of(new BucketRule(ipKey, loginMaxPerIp)));
        }

        String idFingerprint = sha256Prefix(safeId);
        String accountKey = "login:acct:" + safeIp + "|" + idFingerprint;
        String globalIdKey = "login:id:" + idFingerprint;

        return consumeBuckets(List.of(
                new BucketRule(ipKey, loginMaxPerIp),
                new BucketRule(accountKey, loginMaxPerAccount),
                new BucketRule(globalIdKey, loginMaxPerIdentifierGlobal)
        ));
    }

    /**
     * Mereset bucket khusus kombinasi (IP + identifier) saat login berhasil agar pengguna sah
     * tidak terkunci karena salah ketik sebelumnya. Bucket per-IP dan global per-identifier
     * sengaja TIDAK di-reset agar tidak membuka celah penyalahgunaan.
     */
    public void resetLoginAccountLimit(String clientIp, String identifier) {
        String safeIp = normalizeKeyPart(clientIp, "unknown-ip");
        String safeId = normalizeKeyPart(identifier, "");
        if (safeId.isEmpty()) {
            return;
        }
        String accountKey = "login:acct:" + safeIp + "|" + sha256Prefix(safeId);
        WindowBucket bucket = buckets.get(accountKey);
        if (bucket != null) {
            synchronized (bucket) {
                if (!bucket.removed && buckets.get(accountKey) == bucket) {
                    bucket.timestampsMs.clear();
                    bucket.lastUpdatedMs = 0L;
                }
            }
        }
    }

    public RateLimitDecision checkAndConsumeForgotPassword(String clientIp, String email) {
        String safeIp = normalizeKeyPart(clientIp, "unknown-ip");
        String safeEmail = normalizeKeyPart(email, "");

        String ipKey = "forgot:ip:" + safeIp;
        if (safeEmail.isEmpty()) {
            return consumeBuckets(List.of(new BucketRule(ipKey, forgotMaxPerIp)));
        }

        String emailKey = "forgot:email:" + sha256Prefix(safeEmail);
        return consumeBuckets(List.of(
                new BucketRule(ipKey, forgotMaxPerIp),
                new BucketRule(emailKey, forgotMaxPerEmail)
        ));
    }

    public RateLimitDecision checkAndConsumeResetPassword(String clientIp, String rawToken) {
        String safeIp = normalizeKeyPart(clientIp, "unknown-ip");
        String trimmedToken = rawToken != null ? rawToken.trim() : "";

        String ipKey = "reset:ip:" + safeIp;
        if (trimmedToken.isEmpty()) {
            return consumeBuckets(List.of(new BucketRule(ipKey, resetMaxPerIp)));
        }

        // Token Base64URL bersifat case-sensitive sehingga tidak di-lowercase, hanya di-trim lalu di-hash
        String tokenKey = "reset:token:" + sha256Prefix(trimmedToken);
        return consumeBuckets(List.of(
                new BucketRule(ipKey, resetMaxPerIp),
                new BucketRule(tokenKey, resetMaxPerToken)
        ));
    }

    private RateLimitDecision consumeBuckets(List<BucketRule> rawRules) {
        long nowMs = clock.millis();
        maybeCleanupExpiredBuckets(nowMs);

        // Urutkan aturan secara deterministik berdasarkan key agar urutan perolehan lock bebas deadlock
        List<BucketRule> sortedRules = new ArrayList<>(rawRules);
        sortedRules.sort(Comparator.comparing(r -> r.key));

        long windowMs = getWindowMillis();
        int cap = Math.max(1, maxTrackedBuckets);

        // Retry loop mencegah penulisan ke bucket yang baru saja di-evict (orphaned bucket)
        for (int attempt = 0; attempt < 8; attempt++) {
            // Fase 1: Evaluasi seluruh bucket yang SUDAH ADA terlebih dahulu sebelum membuat bucket baru.
            // Jika bucket IP atau bucket eksisting lain sudah melewati limit, tolak segera (429) tanpa
            // mengalokasikan bucket identifier baru (mencegah hard-cap DoS melalui identifier acak).
            long precheckRetryAfter = checkExistingBucketsLimit(sortedRules, nowMs, windowMs);
            if (precheckRetryAfter > 0L) {
                return RateLimitDecision.block(precheckRetryAfter);
            }

            // Fase 2: Pastikan kapasitas tersisa cukup untuk seluruh bucket baru sebelum alokasi
            // (mencegah partial bucket allocation ketika kapasitas hampir penuh).
            int missingBuckets = countMissingBuckets(sortedRules);
            if (missingBuckets > 0 && trackedBucketCount.get() + missingBuckets > cap) {
                maybeCleanupExpiredBuckets(nowMs);
                missingBuckets = countMissingBuckets(sortedRules);
                if (missingBuckets > 0 && trackedBucketCount.get() + missingBuckets > cap) {
                    long retryAfter = Math.max(1L, Math.min(cleanupIntervalSeconds, windowSeconds));
                    return RateLimitDecision.block(retryAfter);
                }
            }

            // Fase 3: Alokasi bucket & evaluasi atomik; rollback bucket kosong baru jika gagal/ditolak/retry.
            List<WindowBucket> acquired = new ArrayList<>(sortedRules.size());
            List<AllocatedBucket> newlyCreated = new ArrayList<>(sortedRules.size());
            boolean committed = false;

            try {
                boolean capacityExhausted = false;
                for (BucketRule rule : sortedRules) {
                    AllocationResult alloc = getOrCreateBucketWithHardCap(rule.key, nowMs);
                    if (alloc == null) {
                        capacityExhausted = true;
                        break;
                    }
                    acquired.add(alloc.bucket);
                    if (alloc.createdNew) {
                        newlyCreated.add(new AllocatedBucket(rule.key, alloc.bucket));
                    }
                }

                if (capacityExhausted) {
                    // Fail-closed saat kapasitas penuh tanpa menghapus bucket aktif
                    long retryAfter = Math.max(1L, Math.min(cleanupIntervalSeconds, windowSeconds));
                    return RateLimitDecision.block(retryAfter);
                }

                RateLimitDecision decision = lockAndEvaluate(0, sortedRules, acquired, nowMs, windowMs);
                if (decision != null) {
                    if (decision.isAllowed()) {
                        committed = true;
                    }
                    return decision;
                }
                // decision == null menandakan salah satu bucket baru saja di-evict oleh cleanup paralel -> rollback & retry
            } finally {
                if (!committed) {
                    rollbackEmptyBuckets(newlyCreated);
                }
            }
        }

        // Fallback fail-closed apabila kontensi ekstrem melebihi batas retry
        return RateLimitDecision.block(1L);
    }

    private long checkExistingBucketsLimit(List<BucketRule> sortedRules, long nowMs, long windowMs) {
        long maxRetryAfter = 0L;
        for (BucketRule rule : sortedRules) {
            WindowBucket existing = buckets.get(rule.key);
            if (existing == null || existing.removed) {
                continue;
            }
            synchronized (existing) {
                if (existing.removed || buckets.get(rule.key) != existing) {
                    continue;
                }
                pruneOldEntries(existing, nowMs, windowMs);
                int limit = Math.max(1, rule.maxRequests);
                if (existing.timestampsMs.size() >= limit) {
                    long retry = computeRetryAfterSeconds(existing, nowMs, windowMs);
                    if (retry > maxRetryAfter) {
                        maxRetryAfter = retry;
                    }
                }
            }
        }
        return maxRetryAfter;
    }

    private int countMissingBuckets(List<BucketRule> sortedRules) {
        int missing = 0;
        for (BucketRule rule : sortedRules) {
            WindowBucket existing = buckets.get(rule.key);
            if (existing == null || existing.removed) {
                missing++;
            }
        }
        return missing;
    }

    /**
     * Menghapus bucket kosong yang baru saja dibuat pada request ini apabila alokasi gagal
     * (kapasitas penuh), request ditolak (429), atau perlu retry. Bucket aktif (timestampsMs tidak kosong)
     * tidak pernah dihapus agar tidak menghilangkan jejak percobaan request paralel lain.
     */
    private void rollbackEmptyBuckets(List<AllocatedBucket> newlyCreated) {
        if (newlyCreated.isEmpty()) {
            return;
        }
        for (AllocatedBucket alloc : newlyCreated) {
            WindowBucket b = alloc.bucket;
            synchronized (b) {
                if (b.removed || buckets.get(alloc.key) != b) {
                    continue;
                }
                if (b.timestampsMs.isEmpty()) {
                    b.removed = true;
                    if (buckets.remove(alloc.key, b)) {
                        trackedBucketCount.decrementAndGet();
                    }
                }
            }
        }
    }

    private RateLimitDecision lockAndEvaluate(
            int index,
            List<BucketRule> sortedRules,
            List<WindowBucket> acquired,
            long nowMs,
            long windowMs
    ) {
        if (index < sortedRules.size()) {
            synchronized (acquired.get(index)) {
                return lockAndEvaluate(index + 1, sortedRules, acquired, nowMs, windowMs);
            }
        }

        // Verifikasi seluruh bucket masih terpasang pada ConcurrentHashMap (anti orphaned bucket)
        for (int i = 0; i < sortedRules.size(); i++) {
            WindowBucket b = acquired.get(i);
            if (b.removed || buckets.get(sortedRules.get(i).key) != b) {
                return null;
            }
        }

        // Prune entri lama dan cek seluruh batas secara atomik
        long maxRetryAfter = 0L;
        for (int i = 0; i < sortedRules.size(); i++) {
            WindowBucket b = acquired.get(i);
            pruneOldEntries(b, nowMs, windowMs);
            int limit = Math.max(1, sortedRules.get(i).maxRequests);
            if (b.timestampsMs.size() >= limit) {
                long retry = computeRetryAfterSeconds(b, nowMs, windowMs);
                if (retry > maxRetryAfter) {
                    maxRetryAfter = retry;
                }
            }
        }

        if (maxRetryAfter > 0L) {
            return RateLimitDecision.block(maxRetryAfter);
        }

        // Seluruh bucket masih memiliki kuota -> catat percobaan secara atomik ke semua bucket
        for (WindowBucket b : acquired) {
            b.timestampsMs.addLast(nowMs);
            b.lastUpdatedMs = nowMs;
        }
        return RateLimitDecision.allow();
    }

    private AllocationResult getOrCreateBucketWithHardCap(String key, long nowMs) {
        WindowBucket existing = buckets.get(key);
        if (existing != null && !existing.removed) {
            return new AllocationResult(existing, false);
        }

        int cap = Math.max(1, maxTrackedBuckets);
        if (trackedBucketCount.get() >= cap) {
            // Coba bersihkan bucket expired (ter-throttle agar tidak CPU spike pada flood)
            maybeCleanupExpiredBuckets(nowMs);
        }

        AllocationResult[] resultHolder = new AllocationResult[1];
        buckets.compute(key, (k, current) -> {
            if (current != null) {
                resultHolder[0] = new AllocationResult(current, false);
                return current;
            }
            // Cek hard cap secara atomik sebelum menyisipkan bucket baru
            while (true) {
                int count = trackedBucketCount.get();
                if (count >= cap) {
                    resultHolder[0] = null;
                    return null;
                }
                if (trackedBucketCount.compareAndSet(count, count + 1)) {
                    WindowBucket fresh = new WindowBucket();
                    fresh.lastUpdatedMs = nowMs;
                    resultHolder[0] = new AllocationResult(fresh, true);
                    return fresh;
                }
            }
        });
        return resultHolder[0];
    }

    private void maybeCleanupExpiredBuckets(long nowMs) {
        long intervalMs = Math.max(1L, cleanupIntervalSeconds) * 1000L;
        long prev = lastCleanupMs.get();
        if (nowMs - prev < intervalMs) {
            return;
        }
        if (lastCleanupMs.compareAndSet(prev, nowMs)) {
            cleanupExpiredBuckets(nowMs);
        }
    }

    private void cleanupExpiredBuckets(long nowMs) {
        long windowMs = getWindowMillis();
        long cutoff = nowMs - windowMs;
        for (Map.Entry<String, WindowBucket> entry : buckets.entrySet()) {
            String key = entry.getKey();
            WindowBucket b = entry.getValue();
            if (b.lastUpdatedMs <= cutoff) {
                synchronized (b) {
                    if (b.removed) {
                        continue;
                    }
                    pruneOldEntries(b, nowMs, windowMs);
                    if (b.timestampsMs.isEmpty()) {
                        b.removed = true;
                        if (buckets.remove(key, b)) {
                            trackedBucketCount.decrementAndGet();
                        }
                    }
                }
            }
        }
    }

    private void pruneOldEntries(WindowBucket bucket, long nowMs, long windowMs) {
        long cutoff = nowMs - windowMs;
        while (!bucket.timestampsMs.isEmpty() && bucket.timestampsMs.peekFirst() <= cutoff) {
            bucket.timestampsMs.pollFirst();
        }
    }

    private long computeRetryAfterSeconds(WindowBucket bucket, long nowMs, long windowMs) {
        Long oldest = bucket.timestampsMs.peekFirst();
        if (oldest == null) {
            return Math.max(1L, windowMs / 1000L);
        }
        long remainingMs = (oldest + windowMs) - nowMs;
        return Math.max(1L, (remainingMs + 999L) / 1000L);
    }

    private long getWindowMillis() {
        long sec = windowSeconds > 0 ? windowSeconds : 900L;
        return sec * 1000L;
    }

    private String sha256Prefix(String value) {
        return TokenRevocationService.sha256Hex(value).substring(0, 24);
    }

    private String normalizeKeyPart(String value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String trimmed = value.trim().toLowerCase(Locale.ROOT);
        return trimmed.isEmpty() ? fallback : trimmed;
    }
}
