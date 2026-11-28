package armyc2.c5isr.renderer.utilities;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Stress tests for {@link LRUCache} under concurrent access.
 * <p>
 * {@code get()} moves the entry it finds to the most-recently-used end of the
 * internal linked list, so it must not run concurrently with another
 * {@code get()} or {@code put()}. If it does, links are lost and the list no
 * longer matches the map: entries become unreachable, walks end early, and
 * later calls throw {@link NullPointerException}.
 * <p>
 * After every round the private list is walked by reflection in both
 * directions and checked against the map.
 */
class LRUCacheConcurrencyTest {

    private static final int CAPACITY = 8;
    private static final int KEY_SPACE = 16;
    private static final int THREADS = Math.max(8, 2 * Runtime.getRuntime().availableProcessors());
    private static final int ROUNDS = 40;
    private static final int OPS_PER_THREAD = 20_000;
    private static final int PUT_PERCENT = 20;
    private static final long TIMEOUT_SECONDS = 30;

    private static final String[] KEYS = new String[KEY_SPACE];
    private static final String[] VALUES = new String[KEY_SPACE];

    static {
        for (int i = 0; i < KEY_SPACE; i++) {
            KEYS[i] = "key-" + i;
            VALUES[i] = "value-of-key-" + i;
        }
    }

    private static final Field LRU_ELEMENT = field(LRUCache.class, "lruElement");
    private static final Field MRU_ELEMENT = field(LRUCache.class, "mruElement");
    private static final Field CONTAINER = field(LRUCache.class, "container");
    // The private nested entry class, taken from the declared type of lruElement.
    private static final Class<?> ENTRY = LRU_ELEMENT.getType();
    private static final Field ENTRY_KEY = field(ENTRY, "key");
    private static final Field ENTRY_NEXT = field(ENTRY, "next");
    private static final Field ENTRY_PREV = field(ENTRY, "prev");

    /** One cache operation, run OPS_PER_THREAD times by each worker. */
    private interface Operation {
        void apply(LRUCache<String> cache, ThreadLocalRandom random);
    }

    @Test
    void concurrentGetsOnResidentKeysKeepListConsistent() throws Exception {
        runRounds(true, (cache, random) -> {
            int i = random.nextInt(CAPACITY); // keys 0..7 are resident; nothing is ever evicted
            String value = cache.get(KEYS[i]);
            if (value == null) {
                fail("get(" + KEYS[i] + ") missed, but the key was resident and nothing was put or evicted");
            }
            assertStoredValue(i, value);
        });
    }

    @Test
    void concurrentMixedGetAndPutKeepListConsistent() throws Exception {
        runRounds(false, (cache, random) -> {
            int i = random.nextInt(KEY_SPACE);
            if (random.nextInt(100) < PUT_PERCENT) {
                cache.put(KEYS[i], VALUES[i]);
            } else {
                String value = cache.get(KEYS[i]);
                if (value != null) {
                    assertStoredValue(i, value);
                }
            }
        });
    }

    private static void assertStoredValue(int keyIndex, String value) {
        if (!VALUES[keyIndex].equals(value)) {
            fail("get(" + KEYS[keyIndex] + ") returned \"" + value + "\", which was never stored under that key");
        }
    }

    /**
     * Runs ROUNDS rounds on a fresh cache each time. All THREADS workers are
     * released together by a latch, and every worker's result is collected
     * with a timeout so a hang fails the test instead of blocking the build.
     */
    private static void runRounds(boolean prefill, Operation operation) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(THREADS, runnable -> {
            Thread thread = new Thread(runnable, "lru-cache-stress");
            thread.setDaemon(true); // a hung worker must not keep the test JVM alive
            return thread;
        });
        try {
            for (int round = 1; round <= ROUNDS; round++) {
                LRUCache<String> cache = new LRUCache<>(CAPACITY);
                Object placeholder = LRU_ELEMENT.get(cache);
                assertNull(ENTRY_KEY.get(placeholder), "the constructor's placeholder node should have a null key");
                if (prefill) {
                    for (int i = 0; i < CAPACITY; i++) {
                        cache.put(KEYS[i], VALUES[i]);
                    }
                    assertListConsistent(cache, placeholder, round, "after prefill");
                }

                CountDownLatch ready = new CountDownLatch(THREADS);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Void>> futures = new ArrayList<>(THREADS);
                for (int t = 0; t < THREADS; t++) {
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        start.await();
                        ThreadLocalRandom random = ThreadLocalRandom.current();
                        for (int op = 0; op < OPS_PER_THREAD; op++) {
                            operation.apply(cache, random);
                        }
                        return null;
                    }));
                }
                if (!ready.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    fail("round " + round + ": workers did not all start within " + TIMEOUT_SECONDS + " s");
                }
                start.countDown();

                for (int t = 0; t < THREADS; t++) {
                    try {
                        futures.get(t).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                    } catch (ExecutionException e) {
                        fail("round " + round + ", worker " + t + " failed: " + e.getCause(), e.getCause());
                    } catch (TimeoutException e) {
                        fail("round " + round + ", worker " + t + " did not finish within "
                                + TIMEOUT_SECONDS + " s (hang or deadlock)");
                    }
                }

                // Future.get() makes every worker's writes visible here.
                assertListConsistent(cache, placeholder, round, "after concurrent operations");
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * Checks that the linked list and the map describe the same set of entries:
     * no cycles, every node is the map's entry for its key, the forward walk
     * from lruElement ends at mruElement and the backward walk ends at
     * lruElement, both walks visit exactly map.size() nodes, and the map holds
     * at most CAPACITY entries.
     */
    private static void assertListConsistent(LRUCache<String> cache, Object placeholder, int round, String when)
            throws IllegalAccessException {
        String where = "round " + round + " " + when + ": ";
        Map<?, ?> map = (Map<?, ?>) CONTAINER.get(cache);
        Object lru = LRU_ELEMENT.get(cache);
        Object mru = MRU_ELEMENT.get(cache);
        int size = map.size();

        assertTrue(size <= CAPACITY, where + "map holds " + size + " entries, more than the capacity of " + CAPACITY);
        if (size == 0) {
            assertSame(lru, mru, where + "empty cache, but lruElement and mruElement differ");
            return;
        }
        assertNotNull(lru, where + "lruElement is null");
        assertNotNull(mru, where + "mruElement is null");

        // Forward: lruElement -> next -> ... -> mruElement.
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        Object node = lru;
        Object last = null;
        int count = 0;
        while (node != null) {
            if (!seen.add(node)) {
                fail(where + "cycle in the forward walk at " + describe(node));
            }
            assertMapsTo(map, node, where + "forward walk: ");
            last = node;
            count++;
            node = ENTRY_NEXT.get(node);
        }
        assertSame(mru, last, where + "forward walk from lruElement ended at " + describe(last)
                + ", not at mruElement " + describe(mru));
        assertEquals(size, count, where + "forward walk visited " + count + " nodes, map has " + size);

        // Backward: mruElement -> prev -> ... -> lruElement. While the first entry ever
        // inserted is the LRU, its prev still points at the constructor's placeholder.
        seen.clear();
        node = mru;
        last = null;
        count = 0;
        while (node != null && node != placeholder) {
            if (!seen.add(node)) {
                fail(where + "cycle in the backward walk at " + describe(node));
            }
            assertMapsTo(map, node, where + "backward walk: ");
            last = node;
            count++;
            node = ENTRY_PREV.get(node);
        }
        assertSame(lru, last, where + "backward walk from mruElement ended at " + describe(last)
                + ", not at lruElement " + describe(lru));
        assertEquals(size, count, where + "backward walk visited " + count + " nodes, map has " + size);
    }

    /** The node must have a key, and the map must hold this exact node under that key. */
    private static void assertMapsTo(Map<?, ?> map, Object node, String where) throws IllegalAccessException {
        Object key = ENTRY_KEY.get(node);
        if (key == null) {
            fail(where + "reached a node with a null key (the placeholder) inside the list");
        }
        Object mapped = map.get(key);
        if (mapped != node) {
            fail(where + "node " + describe(node) + " is not the map's entry for its key ("
                    + (mapped == null ? "key is not in the map" : "map holds a different node") + ")");
        }
    }

    private static String describe(Object node) throws IllegalAccessException {
        if (node == null) {
            return "null";
        }
        Object key = ENTRY_KEY.get(node);
        return key == null ? "<placeholder>" : "'" + key + "'";
    }

    private static Field field(Class<?> owner, String name) {
        try {
            Field f = owner.getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException("LRUCache internals changed: no field " + owner.getSimpleName() + "." + name, e);
        }
    }
}
