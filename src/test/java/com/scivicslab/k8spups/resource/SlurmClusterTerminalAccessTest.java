package com.scivicslab.k8spups.resource;

import com.scivicslab.k8spups.actor.SessionState;
import com.scivicslab.k8spups.actor.SessionStatus;
import com.scivicslab.k8spups.plugin.SlurmClusterPlugin;
import com.scivicslab.k8spups.plugin.ToolPlugin;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The terminal of a Slurm cluster's card opens through the controller's session proxy, for the owner of the session
 * only; the compute nodes are not reachable through it at all.
 */
class SlurmClusterTerminalAccessTest {

    private static final String NS = "user-pods-with-audit";
    private static final SlurmClusterPlugin PLUGIN = new SlurmClusterPlugin();
    private static final Function<String, ToolPlugin> LOOKUP = name -> PLUGIN.displayName().equals(name) ? PLUGIN : null;

    private static SessionStatus alicesCluster() {
        return new SessionStatus("s1", "alice", PLUGIN.displayName(), SessionState.READY, "pups-slurm-cluster-s1",
            "/session/s1/", "", "posix", List.of("pups-slurmd-s1-n1 READY", "pups-slurmd-s1-n2 READY"));
    }

    @Test
    void theOwnerReachesTheTerminalOfTheSessionPod() {
        var r = SessionTarget.resolve("s1", "", null, "ws", List.of(alicesCluster()), LOOKUP, NS);
        assertEquals(SessionTarget.Kind.SESSION, r.kind());
        assertEquals("ws://pups-svc-s1.user-pods-with-audit.svc.cluster.local:8080/", r.url());
    }

    @Test
    void anotherUserIsRefused() {
        // the proxy passes the sessions of the user who sent the request: bob has none of alice's
        var r = SessionTarget.resolve("s1", "", null, "ws", List.of(), LOOKUP, NS);
        assertEquals(SessionTarget.Kind.FORBIDDEN, r.kind());
    }

    @Test
    void aComputeNodeIsNotAnAddressEvenForTheOwner() {
        var r = SessionTarget.resolve("s1-n1", "", null, "http", List.of(alicesCluster()), LOOKUP, NS);
        assertEquals(SessionTarget.Kind.FORBIDDEN, r.kind());
    }
}
