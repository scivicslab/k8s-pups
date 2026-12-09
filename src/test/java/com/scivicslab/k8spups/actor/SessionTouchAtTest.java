package com.scivicslab.k8spups.actor;

import com.scivicslab.k8spups.k8s.SessionInfo;
import com.scivicslab.k8spups.plugin.TerminalPlugin;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The last use reported by the egress meter moves the session's last access forward, never back. */
class SessionTouchAtTest {

    private static Session session() {
        return new Session(new SessionInfo("abc12345-678", "alice", new TerminalPlugin(), List.of(), "lab", null), null);
    }

    @Test
    void aLaterUseMovesLastAccessForward() {
        Session s = session();
        Instant later = Instant.now().plus(Duration.ofMinutes(5));
        s.touchAt(later);
        assertEquals(later, s.lastAccess());
    }

    @Test
    void anEarlierUseDoesNotMoveItBack() {
        Session s = session();
        Instant before = s.lastAccess();
        s.touchAt(before.minus(Duration.ofHours(1)));
        assertEquals(before, s.lastAccess());
    }
}
