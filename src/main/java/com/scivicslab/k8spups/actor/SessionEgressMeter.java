package com.scivicslab.k8spups.actor;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/**
 * What each tool session has sent to the browser, and when the user last used it through a WebSocket. One actor owns
 * these numbers (the actor {@link #ACTOR_NAME}); the HTTP relay, the WebSocket relay and the idle check all reach them
 * through its message queue, so nothing here is shared between threads and nothing needs a lock.
 *
 * <p>The WebSocket relay runs on a Vert.x event loop, which must not wait for an answer. It registers, for each open
 * connection, a way to close it ({@link #watch}); when the bytes a session has sent pass the limit, this actor runs
 * the registered closers of that session.
 */
public final class SessionEgressMeter {

    public static final String ACTOR_NAME = "session-egress-meter";

    private final Clock clock;
    private final Map<String, Long> sentToBrowser = new HashMap<>();
    private final Map<String, Long> relayed = new HashMap<>();
    private final Map<String, Instant> lastBrowserUse = new HashMap<>();
    private final Map<String, Map<Object, Runnable>> closers = new HashMap<>();

    public SessionEgressMeter() {
        this(Clock.systemUTC());
    }

    public SessionEgressMeter(Clock clock) {
        this.clock = clock;
    }

    /** Adds bytes sent to the browser in an HTTP response; returns the session's total so far. */
    public long addSent(String sessionId, long bytes) {
        return sentToBrowser.merge(sessionId, bytes, Long::sum);
    }

    /**
     * Adds bytes the tool sent to the browser in a WebSocket message. When the total passes {@code limit} (0 or less is
     * no limit), every connection registered for the session is closed.
     */
    public void addSentOnWebSocket(String sessionId, long bytes, long limit) {
        long total = addSent(sessionId, bytes);
        if (limit > 0 && total > limit) {
            Map<Object, Runnable> open = closers.remove(sessionId);
            if (open != null) open.values().forEach(Runnable::run);
        }
    }

    /** The bytes the session has sent to the browser so far. */
    public long sent(String sessionId) {
        return sentToBrowser.getOrDefault(sessionId, 0L);
    }

    /** Adds bytes relayed through a WebSocket in either direction. */
    public void addRelayed(String sessionId, long bytes) {
        relayed.merge(sessionId, bytes, Long::sum);
    }

    /** The bytes relayed through the session's WebSockets so far, in both directions. */
    public long relayed(String sessionId) {
        return relayed.getOrDefault(sessionId, 0L);
    }

    /** The user did something in the tool through a WebSocket now. */
    public void browserUsed(String sessionId) {
        lastBrowserUse.put(sessionId, clock.instant());
    }

    /** When each session was last used through a WebSocket. A copy: the caller may keep it. */
    public Map<String, Instant> lastBrowserUses() {
        return Map.copyOf(lastBrowserUse);
    }

    /** Registers how to close one open connection of the session when it passes its limit. */
    public void watch(String sessionId, Object connection, Runnable closer) {
        closers.computeIfAbsent(sessionId, id -> new HashMap<>()).put(connection, closer);
    }

    /** The connection is closed; its closer is no longer needed. */
    public void unwatch(String sessionId, Object connection) {
        Map<Object, Runnable> open = closers.get(sessionId);
        if (open == null) return;
        open.remove(connection);
        if (open.isEmpty()) closers.remove(sessionId);
    }
}
