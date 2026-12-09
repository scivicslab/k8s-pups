package com.scivicslab.k8spups.dataset;

import com.scivicslab.k8spups.dataset.DatasetRepository.SessionAuditRow;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The stop of a session is recorded for each dataset whose start the audit trail holds and whose stop it does not, so
 * that a session the controller took over after a restart (which does not know its mounts) gets its stops too, and no
 * stop is written twice.
 */
class SessionStopAuditTest {

    /** One row the stub was asked to append. */
    record Written(String eventType, String user, String sessionId, String podName, String tool, String dataset,
                   String detail) {}

    /** The audit trail in memory; the open billing records are given as a set of session ids. */
    static class StubRepository extends DatasetRepository {
        final List<SessionAuditRow> rows = new ArrayList<>();
        final List<Written> written = new ArrayList<>();
        final Set<String> openUsage;

        StubRepository(Set<String> openUsage) { this.openUsage = openUsage; }

        void start(String session, String dataset) {
            rows.add(new SessionAuditRow("session.start", "alice", session, "pups-galaxy-" + session, "galaxy", dataset));
        }

        void stop(String session, String dataset) {
            rows.add(new SessionAuditRow("session.stop", "alice", session, "pups-galaxy-" + session, "galaxy", dataset));
        }

        @Override public boolean isAvailable() { return true; }

        @Override public List<SessionAuditRow> sessionAuditRows(String sessionId) {
            return rows.stream().filter(r -> r.sessionId().equals(sessionId)).toList();
        }

        @Override public List<SessionAuditRow> sessionAuditRowsOfOpenUsageExcept(Collection<String> except) {
            return rows.stream().filter(r -> openUsage.contains(r.sessionId()) && !except.contains(r.sessionId())).toList();
        }

        @Override public void addAudit(String eventType, String actor, String user, String sessionId, String podName,
                                       String tool, String dataset, String detail) {
            written.add(new Written(eventType, user, sessionId, podName, tool, dataset, detail));
            rows.add(new SessionAuditRow(eventType, user, sessionId, podName, tool, dataset));
        }
    }

    @Test
    void aRestoredSessionWithTwoStartedDatasetsGetsTwoStops() {
        StubRepository repo = new StubRepository(Set.of());
        repo.start("s1", "JGAD000001");
        repo.start("s1", "JGAD000002");
        new DatasetService(repo, null).auditSessionStop("s1", "stopped by the user");

        assertEquals(List.of(
            new Written("session.stop", "alice", "s1", "pups-galaxy-s1", "galaxy", "JGAD000001", "stopped by the user"),
            new Written("session.stop", "alice", "s1", "pups-galaxy-s1", "galaxy", "JGAD000002", "stopped by the user")),
            repo.written);
    }

    @Test
    void aSessionThatAlreadyHasItsStopsGetsNone() {
        StubRepository repo = new StubRepository(Set.of());
        repo.start("s1", "JGAD000001");
        repo.start("s1", "JGAD000002");
        repo.stop("s1", "JGAD000001");
        repo.stop("s1", "JGAD000002");
        DatasetService service = new DatasetService(repo, null);
        service.auditSessionStop("s1", "stopped by the user");
        assertTrue(repo.written.isEmpty());
    }

    @Test
    void stoppingTwiceWritesTheStopsOnce() {
        StubRepository repo = new StubRepository(Set.of());
        repo.start("s1", "JGAD000001");
        DatasetService service = new DatasetService(repo, null);
        service.auditSessionStop("s1", "stopped by the user");
        service.auditSessionStop("s1", "stopped by the user");
        assertEquals(1, repo.written.size());
    }

    @Test
    void aSessionWithoutDatasetsGetsNone() {
        StubRepository repo = new StubRepository(Set.of());
        repo.start("other", "JGAD000001");
        new DatasetService(repo, null).auditSessionStop("s1", "stopped by the user");
        assertTrue(repo.written.isEmpty());
    }

    @Test
    void theFileLevelViewIsStoppedWithTheSameDetailAsBefore() {
        StubRepository repo = new StubRepository(Set.of());
        repo.start("s1", "JGAD000001");
        repo.start("s1", null);
        new DatasetService(repo, null).auditSessionStop("s1", "lifetime limit reached");

        assertEquals(List.of(
            new Written("session.stop", "alice", "s1", "pups-galaxy-s1", "galaxy", "JGAD000001", "lifetime limit reached"),
            new Written("session.stop", "alice", "s1", "pups-galaxy-s1", "galaxy", null,
                "files granted one by one lifetime limit reached")),
            repo.written);
    }

    @Test
    void onlyTheDatasetStillOpenIsStopped() {
        StubRepository repo = new StubRepository(Set.of());
        repo.start("s1", "JGAD000001");
        repo.start("s1", "JGAD000002");
        repo.stop("s1", "JGAD000001");
        new DatasetService(repo, null).auditSessionStop("s1", "stopped by the user");
        assertEquals(1, repo.written.size());
        assertEquals("JGAD000002", repo.written.get(0).dataset());
    }

    @Test
    void atStartUpTheSessionsThatEndedUnwatchedGetTheirStopsButTakenOverOnesDoNot() {
        StubRepository repo = new StubRepository(Set.of("gone", "taken"));
        repo.start("gone", "JGAD000001");
        repo.start("gone", "JGAD000002");
        repo.start("taken", "JGAD000001");
        repo.start("closedBefore", "JGAD000001");   // billing already closed: an old gap, not filled in

        int n = new DatasetService(repo, null).auditStopsOfSessionsEndedUnwatched(Set.of("taken"),
            "the Pod was gone when the controller started");

        assertEquals(2, n);
        assertEquals(List.of("gone", "gone"), repo.written.stream().map(Written::sessionId).toList());
        assertTrue(repo.written.stream().allMatch(w -> w.detail().equals("the Pod was gone when the controller started")));
    }
}
