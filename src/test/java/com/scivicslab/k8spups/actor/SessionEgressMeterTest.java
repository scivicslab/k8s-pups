package com.scivicslab.k8spups.actor;

import com.scivicslab.pojoactor.core.ActorRef;
import com.scivicslab.pojoactor.core.ActorSystem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The meter actor owns the egress numbers; callers from many threads reach them only through its queue. */
class SessionEgressMeterTest {

    private ActorSystem system;
    private ActorRef<SessionEgressMeter> meter;

    @BeforeEach
    void start() {
        system = new ActorSystem("meter-test");
        meter = system.actorOf(SessionEgressMeter.ACTOR_NAME, new SessionEgressMeter());
    }

    @AfterEach
    void stop() {
        system.terminate();
    }

    @Test
    void addsFromManyThreadsForTwoSessionsMatchTheTotals() throws Exception {
        Thread[] threads = new Thread[8];
        for (int t = 0; t < threads.length; t++) {
            threads[t] = Thread.ofVirtual().start(() -> {
                for (int i = 0; i < 100; i++) {
                    meter.tell(m -> m.addSent("a", 1));
                    meter.tell(m -> m.addRelayed("b", 2));
                }
            });
        }
        for (Thread t : threads) t.join();
        assertEquals(800, meter.ask(m -> m.sent("a")).get(5, TimeUnit.SECONDS));
                assertEquals(1600, meter.ask(m -> m.relayed("b")).get(5, TimeUnit.SECONDS));
    }

    @Test
    void goingOverTheLimitRunsTheRegisteredCloserExactlyOnce() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        Object connection = new Object();
        meter.tell(m -> m.watch("s", connection, runs::incrementAndGet));
        meter.tell(m -> m.addSentOnWebSocket("s", 60, 100));
        meter.tell(m -> m.addSentOnWebSocket("s", 60, 100));
        meter.tell(m -> m.addSentOnWebSocket("s", 60, 100)).get(5, TimeUnit.SECONDS);
        assertEquals(1, runs.get());
    }

    @Test
    void anUnwatchedConnectionIsNotClosed() throws Exception {
        AtomicInteger runs = new AtomicInteger();
        Object connection = new Object();
        meter.tell(m -> m.watch("s", connection, runs::incrementAndGet));
        meter.tell(m -> m.unwatch("s", connection));
        meter.tell(m -> m.addSentOnWebSocket("s", 500, 100)).get(5, TimeUnit.SECONDS);
        assertEquals(0, runs.get());
    }

    @Test
    void onlyBrowserUseIsRecordedAsUse() throws Exception {
        assertTrue(meter.ask(SessionEgressMeter::lastBrowserUses).get(5, TimeUnit.SECONDS).isEmpty());
        meter.tell(m -> m.addSentOnWebSocket("tool-only", 10, 0));
        meter.tell(m -> m.browserUsed("typed"));
        var uses = meter.ask(SessionEgressMeter::lastBrowserUses).get(5, TimeUnit.SECONDS);
        assertTrue(uses.containsKey("typed"));
        assertFalse(uses.containsKey("tool-only"));
    }
}
