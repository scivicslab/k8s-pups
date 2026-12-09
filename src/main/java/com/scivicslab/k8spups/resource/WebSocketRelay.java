package com.scivicslab.k8spups.resource;

import io.vertx.core.http.WebSocketBase;
import io.vertx.core.http.WebSocketFrame;
import io.vertx.core.http.WebSocketFrameType;

/**
 * Connects two WebSockets, the browser's and the tool's, so that every message of one reaches the other and a close of
 * one closes the other. It knows nothing about sessions or users; the caller has decided that the connection is allowed.
 *
 * <p>Both sockets belong to the same Vert.x event loop (the caller opens the tool's socket from the event loop that
 * accepted the browser), so every handler below runs on one thread, one at a time. The relay keeps its own state in
 * plain fields for that reason; nothing is shared with another thread. What is counted goes out through a {@link Tally},
 * which must not wait.
 */
final class WebSocketRelay {

    private WebSocketRelay() {
    }

    /** Where the relay reports what it relays. Called on the event loop: it must not block or wait. */
    interface Tally {
        /** The bytes of one message, in either direction. */
        void relayed(long bytes);

        /** The bytes of one message from the tool to the browser. */
        void sentToBrowser(long bytes);

        /** One message from the browser that counts as the user using the tool. */
        void browserUsed();

        /** One of the two sockets closed. */
        void closed();
    }

    /** A tally that counts nothing. */
    static final Tally NO_TALLY = new Tally() {
        @Override public void relayed(long bytes) { }
        @Override public void sentToBrowser(long bytes) { }
        @Override public void browserUsed() { }
        @Override public void closed() { }
    };

    /** Whether one side has already closed the other; touched only by the handlers of the event loop. */
    private static final class Closing {
        private boolean started;

        /** True the first time it is called. */
        boolean first() {
            if (started) {
                return false;
            }
            started = true;
            return true;
        }
    }

    /**
     * Starts relaying. Both sockets must be open and must not have a frame handler yet.
     *
     * @param isUse only the messages of the browser that this accepts are reported as {@link Tally#browserUsed} (the
     *              first frame of each message is judged; continuation frames are not)
     */
    static void connect(WebSocketBase browser, WebSocketBase tool, Tally tally,
                        java.util.function.Predicate<WebSocketFrame> isUse) {
        Closing closing = new Closing();
        try {
            pipe(browser, tool, tally, isUse, false);
            pipe(tool, browser, tally, frame -> false, true);
            browser.closeHandler(v -> {
                tally.closed();
                closeOther(browser, tool, closing);
            });
            tool.closeHandler(v -> {
                tally.closed();
                closeOther(tool, browser, closing);
            });
            browser.exceptionHandler(e -> closeOther(browser, tool, closing));
            tool.exceptionHandler(e -> closeOther(tool, browser, closing));
        } catch (IllegalStateException closedBeforeConnecting) {
            // One side closed while the other was being connected (a browser that gave up, for instance): no handler
            // can be set on a closed socket, and the close handler that would have closed the other never runs.
            closing.first();
            tally.closed();
            closeQuietly(browser);
            closeQuietly(tool);
            return;
        }
        // A side that closed just before the handlers were set has missed its close event.
        if (browser.isClosed()) {
            tally.closed();
            closeOther(browser, tool, closing);
        } else if (tool.isClosed()) {
            tally.closed();
            closeOther(tool, browser, closing);
        }
    }

    /** Closes both sockets with 1008 (the message violates a policy): the session has sent all it may. Safe on a closed socket. */
    static void closeForLimit(WebSocketBase browser, WebSocketBase tool) {
        for (WebSocketBase socket : new WebSocketBase[] { tool, browser }) {
            try {
                if (!socket.isClosed()) {
                    socket.close((short) 1008, "Data export limit of the session reached");
                }
            } catch (IllegalStateException alreadyClosed) {
                // nothing to close
            }
        }
    }

    private static void closeQuietly(WebSocketBase socket) {
        try {
            if (!socket.isClosed()) {
                socket.close();
            }
        } catch (IllegalStateException alreadyClosed) {
            // nothing to close
        }
    }

    private static void pipe(WebSocketBase from, WebSocketBase to, Tally tally,
                             java.util.function.Predicate<WebSocketFrame> isUse, boolean towardsBrowser) {
        from.frameHandler(frame -> {
            // Each side answers the other's ping by itself; relaying them would answer twice.
            if (frame.isPing() || frame.type() == WebSocketFrameType.PONG) {
                return;
            }
            // The other side may have closed while this message was on its way; the close handler is closing this one.
            try {
                if (to.isClosed()) {
                    return;
                }
                int length = frame.binaryData().length();
                tally.relayed(length);
                if (towardsBrowser) tally.sentToBrowser(length);
                if ((frame.isText() || frame.isBinary()) && isUse.test(frame)) tally.browserUsed();
                to.writeFrame(copyOf(frame));
                if (!to.isClosed() && to.writeQueueFull()) {
                    from.pause();
                    to.drainHandler(v -> from.resume());
                }
            } catch (IllegalStateException closedMeanwhile) {
                // The socket closed between the check and the write: nothing is left to deliver to.
            }
        });
    }

    private static WebSocketFrame copyOf(WebSocketFrame frame) {
        if (frame.isClose()) {
            return frame;
        }
        if (frame.isContinuation()) {
            return WebSocketFrame.continuationFrame(frame.binaryData(), frame.isFinal());
        }
        if (frame.isText()) {
            return WebSocketFrame.textFrame(frame.textData(), frame.isFinal());
        }
        return WebSocketFrame.binaryFrame(frame.binaryData(), frame.isFinal());
    }

    private static void closeOther(WebSocketBase closed, WebSocketBase other, Closing closing) {
        if (!closing.first()) {
            return;
        }
        if (!other.isClosed()) {
            other.close(closeStatus(closed.closeStatusCode()), closed.closeReason());
        }
    }

    /**
     * The status to send on: a received close carries its own status, but 1005 (none given), 1006 (the connection
     * dropped) and 1015 (TLS failure) are reports of what happened locally and must never go on the wire.
     */
    static short closeStatus(Short received) {
        if (received == null || received == 1005) {
            return 1000;
        }
        if (received == 1006 || received == 1015) {
            return 1011;
        }
        return received;
    }
}
