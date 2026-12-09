package com.scivicslab.k8spups.actor;

import com.scivicslab.k8spups.k8s.SessionInfo;
import com.scivicslab.k8spups.plugin.ConnectionType;
import com.scivicslab.k8spups.plugin.ToolPlugin;
import com.scivicslab.pojoactor.core.ActorRef;
import com.scivicslab.pojoactor.core.ActorSystem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The wiring between the egress meter, the sessions and the manager's idle check, with a real actor system and no
 * cluster: the replaced per-connection timer must still keep a used session alive.
 */
class SessionManagerIdleWiringTest {

    private ActorSystem system;
    private ActorRef<SessionManager> self;
    private ActorRef<SessionEgressMeter> meter;

    @BeforeEach
    void start() {
        system = new ActorSystem("idle-wiring-test");
        meter = system.actorOf(SessionEgressMeter.ACTOR_NAME, new SessionEgressMeter());
        // idle limit 10 min; no lifetime, start or failed limit
        self = system.actorOf("session-manager", new SessionManager(null, Map.of("file-browser", plugin()), "ns", 10, 5,
            new SessionTimeouts(10, 0, 0, 0), Set.of()));
    }

    @AfterEach
    void stop() {
        system.terminate();
    }

    private static ToolPlugin plugin() {
        return new ToolPlugin() {
            @Override public String name() { return "file-browser"; }
            @Override public String displayName() { return "File Browser"; }
            @Override public String containerImage() { return "test:latest"; }
            @Override public int containerPort() { return 8080; }
            @Override public ConnectionType connectionType() { return ConnectionType.HTTP; }
        };
    }

    /** A READY session that its user last used an hour ago. */
    private void addIdleSession(String sessionId, String userId) {
        SessionInfo info = new SessionInfo(sessionId, userId, plugin(), List.of(), null, null,
            Collections.emptyMap(), null, null);
        Session session = new Session(info, null);
        session.readyWithLastAccess(Instant.now().minus(Duration.ofHours(1)));
        self.createChild("session-" + sessionId, session);
    }

    @Test
    void aSessionWhoseUserTypedThroughAWebSocketIsNotStoppedAsIdle() throws Exception {
        addIdleSession("typed", "alice");
        addIdleSession("watched", "bob");
        meter.tell(m -> m.browserUsed("typed"));                 // what the relay tells for a message of the browser
        meter.tell(m -> m.addSentOnWebSocket("watched", 500, 0)); // the tool alone drew on the screen

        self.tell(m -> m.checkIdleSessions(self)).get(10, TimeUnit.SECONDS);

        Set<String> alive = self.ask(m -> m.getSessionIds(self)).get(5, TimeUnit.SECONDS);
        assertTrue(alive.contains("typed"), "a session in use is kept: " + alive);
        assertEquals(Set.of("typed"), alive, "a session with only tool output is stopped");
    }

    /** The WebSocket proxy needs a user's sessions and the tools in one answer, so that it waits for one message only. */
    @Test
    void oneAskReturnsTheSessionsOfTheUserAndTheTools() throws Exception {
        addIdleSession("a1", "alice");
        addIdleSession("a2", "alice");
        addIdleSession("b1", "bob");

        SessionManager.SessionsAndTools both = self.ask(m -> m.getSessionsAndTools(self, "alice")).get(5, TimeUnit.SECONDS);

        assertEquals(Set.of("a1", "a2"),
            both.sessions().stream().map(SessionStatus::sessionId).collect(java.util.stream.Collectors.toSet()));
        assertEquals(List.of("file-browser"), both.tools().stream().map(ToolPlugin::name).toList());
    }
}
