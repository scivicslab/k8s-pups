package com.scivicslab.k8spups.actor;

import com.scivicslab.k8spups.k8s.K8sApiClient;
import com.scivicslab.k8spups.k8s.SessionInfo;
import com.scivicslab.k8spups.plugin.SlurmClusterPlugin;
import com.scivicslab.pojoactor.core.ActorRef;
import com.scivicslab.pojoactor.core.ActorSystem;
import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.api.model.PodBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A session with node Pods (the Slurm cluster): each node has a Session actor of its own, a child of the session's
 * actor; the user's list and limit count the session once; stopping the session stops every node before its own Pod is
 * deleted; after a controller restart the nodes are taken over from their labels. The actors run in a real actor system
 * with sessions that never reach Kubernetes.
 */
class SessionNodesTest {

    private ActorSystem system;
    private final List<String> events = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void start() {
        system = new ActorSystem("session-nodes-test");
    }

    @AfterEach
    void stop() {
        system.terminate();
    }

    private static SessionInfo cluster(String sessionId, String userId, int nodes) {
        return new SessionInfo(sessionId, userId, new SlurmClusterPlugin(), List.of(), null, null,
            Map.of(SlurmClusterPlugin.NODES, String.valueOf(nodes)), null, "posix", List.of(), Map.of());
    }

    /** The session's actor: its nodes are {@link Node}s, and its own Pod is "deleted" into the event list. */
    private final class Parent extends Session {
        Parent(SessionInfo info) {
            super(info, null);
        }

        @Override
        Session newNodeSession(SessionInfo nodeInfo) {
            return new Node(nodeInfo);
        }

        @Override
        void deleteOwnPod() {
            events.add("delete " + getSessionId());
        }
    }

    /** A node's actor that records its start, take-over and deletion. */
    private final class Node extends Session {
        Node(SessionInfo info) {
            super(info, null);
        }

        @Override
        public void start(ActorRef<Session> self) {
            events.add("start " + getSessionId() + " " + getInfo().podName());
        }

        @Override
        public void attachToExisting(ActorRef<Session> self, Pod pod) {
            events.add("attach " + getSessionId() + " " + pod.getMetadata().getName());
        }

        @Override
        void deleteOwnPod() {
            events.add("delete " + getSessionId());
        }
    }

    private ActorRef<Session> startedCluster(ActorRef<Session> ref) throws Exception {
        ref.tell(s -> s.startNodes(ref)).get();
        return ref;
    }

    @Test
    void oneNodeActorPerComputeNodeEachStartingItsOwnPod() throws Exception {
        ActorRef<Session> ref = system.actorOf("session-s1", (Session) new Parent(cluster("s1", "alice", 2)));
        startedCluster(ref);
        assertEquals(Set.of("s1-n1", "s1-n2"), ref.ask(Session::nodeSessionIds).get());
        assertEquals(Set.of("s1", "s1-n1", "s1-n2"), ref.ask(Session::podSessionIds).get());
        // getStatus asks each node after its start message, so both starts are done by now
        SessionStatus status = ref.ask(Session::getStatus).get();
        assertEquals(2, status.nodePods().size());
        assertTrue(status.nodePods().get(0).startsWith("pups-slurmd-s1-n1 "), status.nodePods().toString());
        assertTrue(events.containsAll(List.of("start s1-n1 pups-slurmd-s1-n1", "start s1-n2 pups-slurmd-s1-n2")), events.toString());
    }

    @Test
    void stoppingTheSessionStopsEveryNodeBeforeDeletingItsOwnPod() throws Exception {
        ActorRef<Session> ref = startedCluster(system.actorOf("session-s1", (Session) new Parent(cluster("s1", "alice", 2))));
        ref.tell(s -> s.stop("stopped by the user")).get();
        List<String> deletes = events.stream().filter(e -> e.startsWith("delete")).toList();
        assertEquals(3, deletes.size(), events.toString());
        assertEquals("delete s1", deletes.get(2), "the session's own Pod goes last");
        assertEquals(Set.of("delete s1-n1", "delete s1-n2"), Set.copyOf(deletes.subList(0, 2)));
        assertTrue(ref.ask(Session::nodeSessionIds).get().isEmpty());
        assertTrue(ref.getNamesOfChildren().isEmpty(), "the node actors are taken out of the session's children");
        // a second stop does not stop anything again
        ref.tell(s -> s.stop("again")).get();
        assertEquals(3, events.stream().filter(e -> e.startsWith("delete")).count());
    }

    @Test
    void theUsersListAndLimitCountTheClusterOnce() throws Exception {
        ActorRef<SessionManager> manager = system.actorOf("session-manager",
            new SessionManager(null, Map.of(), "ns", 10, 2, new SessionTimeouts(60, 600, 15, 10), Set.of()));
        ActorRef<Session> ref = manager.createChild("session-s1", (Session) new Parent(cluster("s1", "alice", 3)));
        startedCluster(ref);
        assertEquals(1, manager.ask(m -> m.getUserSessions(manager, "alice")).get().size());
        assertEquals(Set.of("s1"), manager.ask(m -> m.getSessionIds(manager)).get());
        // 2 per user: with the cluster of 4 Pods the user may still start one more session
        assertNull(manager.ask(m -> m.launchRefusal(manager, "alice", false)).get());
    }

    private static Pod nodePod(String name, String sessionId, String parent, String index, String phase) {
        return new PodBuilder()
            .withNewMetadata().withName(name)
                .addToLabels("session", sessionId)
                .addToLabels(K8sApiClient.PARENT_SESSION_LABEL, parent)
                .addToLabels(K8sApiClient.NODE_INDEX_LABEL, index)
                .addToLabels(K8sApiClient.POD_GROUP_LABEL, parent)
            .endMetadata()
            .withNewStatus().withPhase(phase).endStatus()
            .build();
    }

    private static Pod sessionPod(String name, String sessionId, String phase) {
        return new PodBuilder()
            .withNewMetadata().withName(name).addToLabels("session", sessionId).endMetadata()
            .withNewStatus().withPhase(phase).endStatus()
            .build();
    }

    @Test
    void afterARestartTheRunningNodePodsGoBackToTheirSessionFromTheirLabels() throws Exception {
        List<Pod> pods = List.of(
            sessionPod("pups-slurm-cluster-s1", "s1", "Running"),
            nodePod("pups-slurmd-s1-n1", "s1-n1", "s1", "1", "Running"),
            nodePod("pups-slurmd-s1-n2", "s1-n2", "s1", "2", "Running"),
            nodePod("pups-slurmd-s1-n3", "s1-n3", "s1", "3", "Failed"),
            nodePod("pups-slurmd-s9-n1", "s9-n1", "s9", "1", "Running"),
            sessionPod("pups-terminal-t1", "t1", "Running"));
        Map<String, List<Pod>> nodesOf = K8sPupsActorSystem.runningNodePodsBySession(pods);
        assertEquals(Set.of("s1", "s9"), nodesOf.keySet());
        assertEquals(2, nodesOf.get("s1").size(), "a node Pod that is not running is not taken over");
        assertEquals(Set.of("s1", "t1"), K8sPupsActorSystem.runningSessionPods(pods),
            "node Pods are not sessions of their own; s9 has no session Pod, so its node is deleted");

        ActorRef<Session> ref = system.actorOf("session-s1", (Session) new Parent(cluster("s1", "alice", 2)));
        List<Pod> mine = nodesOf.get("s1");
        ref.tell(s -> s.attachNodes(ref, mine)).get();
        assertEquals(Set.of("s1-n1", "s1-n2"), ref.ask(Session::nodeSessionIds).get());
        ref.ask(Session::getStatus).get();   // after the nodes' attach messages
        assertTrue(events.containsAll(List.of("attach s1-n1 pups-slurmd-s1-n1", "attach s1-n2 pups-slurmd-s1-n2")),
            events.toString());
        // and the restored session stops them like the ones it started
        ref.tell(s -> s.stop("idle")).get();
        assertEquals("delete s1", events.get(events.size() - 1));
    }
}
