package com.scivicslab.k8spups.k8s;

import com.scivicslab.k8spups.plugin.NodePodPlugin;
import com.scivicslab.k8spups.plugin.SlurmClusterPlugin;
import com.scivicslab.k8spups.plugin.TerminalPlugin;
import io.fabric8.kubernetes.api.model.Container;
import io.fabric8.kubernetes.api.model.EnvVar;
import io.fabric8.kubernetes.api.model.EnvVarBuilder;
import io.fabric8.kubernetes.api.model.SecurityContext;
import io.fabric8.kubernetes.api.model.SecurityContextBuilder;
import io.fabric8.kubernetes.api.model.VolumeMount;
import io.fabric8.kubernetes.api.model.VolumeMountBuilder;
import io.fabric8.kubernetes.api.model.networking.v1.NetworkPolicy;
import io.fabric8.kubernetes.api.model.networking.v1.NetworkPolicyPeer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The N+1 Pods of a Slurm cluster session: their labels, the containers of the session's Pod, and the NetworkPolicy that
 * lets the Pods of one session reach each other on the Slurm ports and nothing else.
 */
class PodGroupTest {

    private static SessionInfo session(Map<String, String> params) {
        return new SessionInfo("s1", "alice", new SlurmClusterPlugin(), List.of(), null, null, params, null, "posix",
            List.of(), Map.of());
    }

    @Test
    void aSessionOfTwoNodesHasThreePodsOfOneGroupEachWithItsOwnSessionLabel() {
        SessionInfo info = session(Map.of(SlurmClusterPlugin.NODES, "2"));
        List<SessionInfo> pods = new ArrayList<>();
        pods.add(info);
        for (NodePodPlugin node : info.toolPlugin().nodePlugins(info.sessionId(), info.podName(), info.userParams())) {
            pods.add(info.forNode(node));
        }
        assertEquals(3, pods.size());
        Set<String> names = new HashSet<>();
        Set<String> sessionLabels = new HashSet<>();
        for (SessionInfo p : pods) {
            Map<String, String> labels = K8sApiClient.podLabels(p, "posix");
            assertEquals("s1", labels.get(K8sApiClient.POD_GROUP_LABEL));
            assertEquals("alice", p.userId());
            names.add(p.podName());
            sessionLabels.add(labels.get("session"));
        }
        assertEquals(Set.of("pups-slurm-cluster-s1", "pups-slurmd-s1-n1", "pups-slurmd-s1-n2"), names);
        // The Service of the session selects session=s1: only the session's own Pod carries it
        assertEquals(Set.of("s1", "s1-n1", "s1-n2"), sessionLabels);
    }

    @Test
    void aNodePodNamesItsSessionAndNumberAndMountsTheSessionsS3Credentials() {
        SessionInfo info = session(Map.of());
        SessionInfo node = info.forNode(info.toolPlugin().nodePlugin("s1", info.podName(), 2));
        Map<String, String> labels = K8sApiClient.podLabels(node, "posix");
        assertEquals("s1", labels.get(K8sApiClient.PARENT_SESSION_LABEL));
        assertEquals("2", labels.get(K8sApiClient.NODE_INDEX_LABEL));
        assertEquals("slurmd", labels.get("tool"));
        assertEquals(info.podName(), K8sApiClient.s3CredentialsPodName(node));
        assertEquals(info.podName(), K8sApiClient.s3CredentialsPodName(info));
        // what the user typed reaches the nodes too (SLURM_NODE_CPUS and the like become their environment)
        assertEquals(info.userParams(), node.userParams());
        assertEquals("posix", node.userStorageType());
    }

    @Test
    void aToolWithoutNodesHasNoGroupLabel() {
        SessionInfo info = new SessionInfo("t1", "bob", new TerminalPlugin(), List.of(), null, null);
        Map<String, String> labels = K8sApiClient.podLabels(info, "posix");
        assertFalse(labels.containsKey(K8sApiClient.POD_GROUP_LABEL));
        assertFalse(labels.containsKey(K8sApiClient.PARENT_SESSION_LABEL));
    }

    @Test
    void theSessionPodGetsTheSetupStepAndThreeMoreContainersWithTheToolsMountsAndEnvironment() {
        SlurmClusterPlugin plugin = new SlurmClusterPlugin();
        List<EnvVar> env = List.of(new EnvVarBuilder().withName("PUPS_USER_ID").withValue("alice").build());
        List<VolumeMount> mounts = List.of(
            new VolumeMountBuilder().withName("user-data").withMountPath("/data").build(),
            new VolumeMountBuilder().withName("writable-0").withMountPath("/run").build());
        SecurityContext sc = new SecurityContextBuilder().withReadOnlyRootFilesystem(true).build();
        Container init = K8sApiClient.initContainerOf(plugin, "img", env, mounts, sc);
        assertEquals("tool-init", init.getName());
        assertEquals(List.of("bash", "/opt/slurm-cluster/setup.sh"), init.getCommand());
        List<Container> extras = K8sApiClient.extraContainersOf(plugin, "img", env, mounts, sc);
        assertEquals(List.of("slurmctld", "slurmdbd", "mariadb"), extras.stream().map(Container::getName).toList());
        for (Container c : extras) {
            assertEquals("img", c.getImage());
            assertEquals(mounts, c.getVolumeMounts());
            assertEquals(env, c.getEnv());
            assertEquals(sc, c.getSecurityContext());
            assertNotNull(c.getResources().getLimits().get("memory"));
        }
        assertNull(K8sApiClient.initContainerOf(new TerminalPlugin(), "img", env, mounts, sc));
        assertTrue(K8sApiClient.extraContainersOf(new TerminalPlugin(), "img", env, mounts, sc).isEmpty());
    }

    @Test
    void theNetworkPolicyLetsOnlyTheSessionsPodsReachEachOtherOnTheSlurmPorts() {
        NetworkPolicy np = K8sApiClient.podGroupNetworkPolicy("user-pods-with-audit", "s1");
        assertEquals("slurm-s1", np.getMetadata().getName());
        assertEquals("user-pods-with-audit", np.getMetadata().getNamespace());
        assertEquals(Map.of("pod-group", "s1"), np.getSpec().getPodSelector().getMatchLabels());
        assertEquals(List.of("Ingress", "Egress"), np.getSpec().getPolicyTypes());
        assertEquals(1, np.getSpec().getIngress().size());
        assertEquals(1, np.getSpec().getEgress().size());
        List<NetworkPolicyPeer> peers = new ArrayList<>(np.getSpec().getIngress().get(0).getFrom());
        peers.addAll(np.getSpec().getEgress().get(0).getTo());
        assertEquals(2, peers.size());
        for (NetworkPolicyPeer peer : peers) {
            assertNull(peer.getIpBlock(), "no address outside the namespace");
            assertNull(peer.getNamespaceSelector(), "no other namespace (the controller's included)");
            assertEquals(Map.of("pod-group", "s1"), peer.getPodSelector().getMatchLabels());
        }
        for (var ports : List.of(np.getSpec().getIngress().get(0).getPorts(), np.getSpec().getEgress().get(0).getPorts())) {
            assertEquals(List.of(6817, 6818), ports.stream().map(p -> p.getPort().getIntVal()).toList());
            assertTrue(ports.stream().allMatch(p -> "TCP".equals(p.getProtocol())));
        }
    }
}
