package com.credithc.kmsgw.cache;

import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory DEK cache. TTL default 24h. Keys are encvid. Values are plaintext DEK bytes.
 * Never persisted. Cleared on process restart.
 */
public final class DekCache {

    public static final long DEFAULT_TTL_MS = 24L * 3600L * 1000L;

    private static final class Entry {
        final byte[] dek;
        final long expireAtMs;

        Entry(byte[] dek, long expireAtMs) {
            this.dek = dek;
            this.expireAtMs = expireAtMs;
        }
    }

    private final ConcurrentHashMap<String, Entry> map = new ConcurrentHashMap<String, Entry>();
    private final long ttlMs;

    public DekCache(long ttlMs) {
        this.ttlMs = ttlMs > 0 ? ttlMs : DEFAULT_TTL_MS;
    }

    public byte[] get(String encvid) {
        Entry e = map.get(encvid);
        if (e == null) {
            return null;
        }
        if (System.currentTimeMillis() > e.expireAtMs) {
            map.remove(encvid, e);
            return null;
        }
        return e.dek;
    }

    public void put(String encvid, byte[] dek) {
        map.put(encvid, new Entry(dek, System.currentTimeMillis() + ttlMs));
    }

    public void clear() {
        map.clear();
    }

    public long ttlMs() {
        return ttlMs;
    }

    public int size() {
        return map.size();
    }
}
