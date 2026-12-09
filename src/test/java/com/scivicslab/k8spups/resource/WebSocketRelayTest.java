package com.scivicslab.k8spups.resource;

import com.scivicslab.k8spups.actor.SessionEgressMeter;
import com.scivicslab.pojoactor.core.ActorRef;
import com.scivicslab.pojoactor.core.ActorSystem;
import io.vertx.core.Vertx;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.WebSocket;
import io.vertx.core.http.WebSocketClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A browser, a relay and a tool on loopback sockets: messages go through both ways, and a close on either side closes
 * the other. No cluster, no external service.
 */
class WebSocketRelayTest {

    private Vertx vertx;
    private HttpServer toolServer;
    private HttpServer relayServer;
    private WebSocketClient client;
    private final CountingTally tally = new CountingTally();
    private final CountDownLatch toolSawClose = new CountDownLatch(1);
    private final AtomicReference<Short> toolSawCloseStatus = new AtomicReference<>();
    private volatile io.vertx.core.http.ServerWebSocket toolSide;

    @BeforeEach
    void start() throws Exception {
        vertx = Vertx.vertx();
        client = vertx.createWebSocketClient();

        toolServer = vertx.createHttpServer().webSocketHandler(ws -> {
            toolSide = ws;
            ws.textMessageHandler(m -> ws.writeTextMessage("echo:" + m));
            ws.binaryMessageHandler(b -> ws.writeBinaryMessage(b));
            ws.closeHandler(v -> {
                toolSawCloseStatus.set(ws.closeStatusCode());
                toolSawClose.countDown();
            });
        });
        toolServer.listen(0).toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);

        relayServer = vertx.createHttpServer().webSocketHandler(browserSide -> {
            browserSide.pause();
            client.connect(toolServer.actualPort(), "localhost", "/").onSuccess(tool -> {
                WebSocketRelay.connect(browserSide, tool, tally, frame -> true);
                browserSide.resume();
            });
        });
        relayServer.listen(0).toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    @AfterEach
    void stop() throws Exception {
        vertx.close().toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    private WebSocket browser() throws Exception {
        return client.connect(relayServer.actualPort(), "localhost", "/")
            .toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
    }

    @Test
    void aTextMessageGoesToTheToolAndTheAnswerComesBack() throws Exception {
        WebSocket browser = browser();
        AtomicReference<String> got = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        browser.textMessageHandler(m -> {
            got.set(m);
            latch.countDown();
        });
        browser.writeTextMessage("hello");
        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertEquals("echo:hello", got.get());
        assertTrue(tally.relayed.get() >= "hello".length() + "echo:hello".length());
    }

    /** What the user does counts as use of the session; what the tool shows on its own does not. */
    @Test
    void onlyTheMessagesOfTheBrowserAreCountedAsUse() throws Exception {
        WebSocket browser = browser();
        CountDownLatch connected = new CountDownLatch(1);
        browser.textMessageHandler(m -> connected.countDown());
        browser.writeTextMessage("first key");          // the relay is connected end to end once this is answered
        assertTrue(connected.await(5, TimeUnit.SECONDS));
        assertEquals(1, tally.used.get());

        CountDownLatch pushed = new CountDownLatch(3);
        browser.textMessageHandler(m -> pushed.countDown());
        toolSide.writeTextMessage("tool output 1");
        toolSide.writeTextMessage("tool output 2");
        toolSide.writeTextMessage("tool output 3");
        assertTrue(pushed.await(5, TimeUnit.SECONDS));
        assertEquals(1, tally.used.get(), "what the tool shows on its own is not use");

        CountDownLatch answered = new CountDownLatch(1);
        browser.textMessageHandler(m -> answered.countDown());
        browser.writeTextMessage("a key the user typed");
        assertTrue(answered.await(5, TimeUnit.SECONDS));
        assertEquals(2, tally.used.get());
    }

    @Test
    void aBinaryMessageIsRelayedUnchanged() throws Exception {
        WebSocket browser = browser();
        AtomicReference<byte[]> got = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        browser.binaryMessageHandler(b -> {
            got.set(b.getBytes());
            latch.countDown();
        });
        byte[] payload = new byte[70_000];            // larger than one default frame, so it is split into frames
        for (int i = 0; i < payload.length; i++) {
            payload[i] = (byte) (i * 31);
        }
        browser.writeBinaryMessage(Buffer.buffer(payload));
        assertTrue(latch.await(10, TimeUnit.SECONDS));
        assertArrayEquals(payload, got.get());
    }

    @Test
    void whenTheBrowserClosesTheToolSeesTheSameClose() throws Exception {
        WebSocket browser = browser();
        browser.writeTextMessage("ping the path");     // make sure the relay is connected end to end
        CountDownLatch answered = new CountDownLatch(1);
        browser.textMessageHandler(m -> answered.countDown());
        assertTrue(answered.await(5, TimeUnit.SECONDS));

        browser.close((short) 1001, "going away");
        assertTrue(toolSawClose.await(5, TimeUnit.SECONDS));
        assertEquals((short) 1001, toolSawCloseStatus.get());
    }

    @Test
    void whenTheToolClosesTheBrowserSeesTheSameClose() throws Exception {
        WebSocket browser = browser();
        browser.writeTextMessage("x");
        CountDownLatch answered = new CountDownLatch(1);
        browser.textMessageHandler(m -> answered.countDown());
        assertTrue(answered.await(5, TimeUnit.SECONDS));

        CountDownLatch browserSawClose = new CountDownLatch(1);
        AtomicReference<Short> status = new AtomicReference<>();
        browser.closeHandler(v -> {
            status.set(browser.closeStatusCode());
            browserSawClose.countDown();
        });
        toolSide.close((short) 4001, "tool finished");
        assertTrue(browserSawClose.await(5, TimeUnit.SECONDS));
        assertEquals((short) 4001, status.get());
    }

    @Test
    void messagesThatArriveAfterTheOtherSideClosedAreDroppedWithoutAnUncaughtException() throws Exception {
        var uncaught = new java.util.concurrent.CopyOnWriteArrayList<Throwable>();
        vertx.exceptionHandler(uncaught::add);
        for (int i = 0; i < 30; i++) {
            WebSocket browser = browser();
            browser.writeTextMessage("x");
            browser.close();              // the tool's answer is still on its way when the browser side is gone
        }
        Thread.sleep(1500);
        assertTrue(uncaught.isEmpty(), "uncaught " + uncaught.size() + ", the first: " + stackOf(uncaught));
    }

    /** A tally that counts into atomics (test code may use them) and records the thread of each close handler. */
    private static final class CountingTally implements WebSocketRelay.Tally {
        final AtomicLong relayed = new AtomicLong();
        final AtomicLong sent = new AtomicLong();
        final AtomicLong used = new AtomicLong();
        final java.util.List<Thread> closeThreads = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override public void relayed(long bytes) { relayed.addAndGet(bytes); }
        @Override public void sentToBrowser(long bytes) { sent.addAndGet(bytes); }
        @Override public void browserUsed() { used.incrementAndGet(); }
        @Override public void closed() { closeThreads.add(Thread.currentThread()); }
    }

    /**
     * A second relay in front of the same tool, wired to the real meter actor as SessionWebSocketProxy does: the bytes
     * the tool sends are told to the meter, and the meter runs the registered closer once the session is over limit.
     */
    private int relayWithLimit(ActorRef<SessionEgressMeter> meter, long limit, AtomicLong closerRuns) throws Exception {
        HttpServer limited = vertx.createHttpServer().webSocketHandler(browserSide -> {
            browserSide.pause();
            io.vertx.core.Context context = vertx.getOrCreateContext();
            client.connect(toolServer.actualPort(), "localhost", "/").onSuccess(tool -> {
                meter.tell(m -> m.watch("s1", browserSide, () -> {
                    closerRuns.incrementAndGet();
                    context.runOnContext(v -> WebSocketRelay.closeForLimit(browserSide, tool));
                }));
                WebSocketRelay.connect(browserSide, tool, new WebSocketRelay.Tally() {
                    @Override public void relayed(long bytes) { meter.tell(m -> m.addRelayed("s1", bytes)); }
                    @Override public void sentToBrowser(long bytes) { meter.tell(m -> m.addSentOnWebSocket("s1", bytes, limit)); }
                    @Override public void browserUsed() { meter.tell(m -> m.browserUsed("s1")); }
                    @Override public void closed() { meter.tell(m -> m.unwatch("s1", browserSide)); }
                }, frame -> true);
                browserSide.resume();
            });
        });
        return limited.listen(0).toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS).actualPort();
    }

    /** A session that has sent more than its limit to the browser is cut with 1008, on both sides, and its closer runs once. */
    @Test
    void whatTheToolSendsOverTheLimitClosesBothSidesWith1008() throws Exception {
        ActorSystem system = new ActorSystem("relay-test");
        try {
            ActorRef<SessionEgressMeter> meter = system.actorOf(SessionEgressMeter.ACTOR_NAME, new SessionEgressMeter());
            AtomicLong closerRuns = new AtomicLong();
            int port = relayWithLimit(meter, 100, closerRuns);
            WebSocket browser = client.connect(port, "localhost", "/")
                .toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
            CountDownLatch answered = new CountDownLatch(1);
            CountDownLatch browserSawClose = new CountDownLatch(1);
            AtomicReference<Short> browserStatus = new AtomicReference<>();
            browser.textMessageHandler(m -> answered.countDown());
            browser.closeHandler(v -> {
                browserStatus.set(browser.closeStatusCode());
                browserSawClose.countDown();
            });
            browser.writeTextMessage("hi");
            assertTrue(answered.await(5, TimeUnit.SECONDS));

            String fifty = "a".repeat(50);
            toolSide.writeTextMessage(fifty);
            toolSide.writeTextMessage(fifty);
            assertTrue(browserSawClose.await(5, TimeUnit.SECONDS));
            assertTrue(toolSawClose.await(5, TimeUnit.SECONDS));

            assertEquals((short) 1008, browserStatus.get());
            assertEquals((short) 1008, toolSawCloseStatus.get());
            assertEquals(1, closerRuns.get(), "the closer of the connection runs once");
            assertEquals(2L * 50 + "echo:hi".length(), meter.ask(m -> m.sent("s1")).get(5, TimeUnit.SECONDS));
        } finally {
            system.terminate();
        }
    }

    /** Under the limit nothing is closed and what goes to the browser is counted by the meter actor. */
    @Test
    void underTheLimitTheToolsMessagesAreRelayedAndCounted() throws Exception {
        ActorSystem system = new ActorSystem("relay-test2");
        try {
            ActorRef<SessionEgressMeter> meter = system.actorOf(SessionEgressMeter.ACTOR_NAME, new SessionEgressMeter());
            int port = relayWithLimit(meter, 1_000_000, new AtomicLong());
            WebSocket browser = client.connect(port, "localhost", "/")
                .toCompletionStage().toCompletableFuture().get(5, TimeUnit.SECONDS);
            CountDownLatch answered = new CountDownLatch(3);
            browser.textMessageHandler(m -> answered.countDown());
            browser.writeTextMessage("one");
            browser.writeTextMessage("two");
            browser.writeTextMessage("three");
            assertTrue(answered.await(5, TimeUnit.SECONDS));
            long expected = "echo:one".length() + "echo:two".length() + "echo:three".length();
            assertEquals(expected, meter.ask(m -> m.sent("s1")).get(5, TimeUnit.SECONDS));
            assertEquals(expected + "one".length() + "two".length() + "three".length(),
                meter.ask(m -> m.relayed("s1")).get(5, TimeUnit.SECONDS));
            assertEquals(1L, toolSawClose.getCount(), "nothing was closed");
        } finally {
            system.terminate();
        }
    }

    /** The premise of the plain-boolean close guard: both close handlers run on one event-loop thread, and the other side is closed once. */
    @Test
    void bothCloseHandlersRunOnOneThreadAndTheOtherSideIsClosedOnce() throws Exception {
        WebSocket browser = browser();
        CountDownLatch answered = new CountDownLatch(1);
        browser.textMessageHandler(m -> answered.countDown());
        browser.writeTextMessage("x");
        assertTrue(answered.await(5, TimeUnit.SECONDS));
        browser.close((short) 1000, "bye");
        assertTrue(toolSawClose.await(5, TimeUnit.SECONDS));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (tally.closeThreads.size() < 2 && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertEquals(2, tally.closeThreads.size());
        assertEquals(tally.closeThreads.get(0), tally.closeThreads.get(1));
    }

    private static String stackOf(java.util.List<Throwable> uncaught) {
        if (uncaught.isEmpty()) {
            return "";
        }
        var w = new java.io.StringWriter();
        uncaught.get(0).printStackTrace(new java.io.PrintWriter(w));
        return w.toString();
    }
}
