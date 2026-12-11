package com.scivicslab.k8spups.plugin;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The tool "Slurm Cluster" (work plan PerUserSlurmSetupW206_261209_oo01, step 5): the session's Pod and its N compute
 * node Pods, from what the user typed into the launch form.
 */
class SlurmClusterPluginTest {

    private final SlurmClusterPlugin plugin = new SlurmClusterPlugin();

    @Test
    void theFormGivesOneNodePodPerComputeNodeWithItsCpusAndMemory() {
        List<NodePodPlugin> nodes = plugin.nodePlugins("s1", "pups-slurm-cluster-s1",
            Map.of(SlurmClusterPlugin.NODES, "3", SlurmClusterPlugin.NODE_CPUS, "4", SlurmClusterPlugin.NODE_MEMORY_GIB, "8"));
        assertEquals(3, nodes.size());
        for (int i = 0; i < 3; i++) {
            NodePodPlugin n = nodes.get(i);
            assertEquals(i + 1, n.index());
            assertEquals("s1", n.parentSessionId());
            assertEquals("pups-slurm-cluster-s1", n.parentPodName());
            assertEquals("s1-n" + (i + 1), n.nodeSessionId());
            assertEquals(Map.of("cpu", "4", "memory", "8Gi"), n.resourceRequests());
            assertEquals(n.resourceRequests(), n.resourceLimits());
            assertEquals(0, n.containerPort(), "a node Pod has no port, so no Service");
            assertEquals(SlurmClusterPlugin.NAME, n.imageName(), "a node runs the image of the cluster");
            assertEquals("s1", n.environmentVariables().get("SLURM_CLUSTER_SESSION"));
            assertTrue(n.formsPodGroup());
        }
    }

    @Test
    void aBlankFormGivesTheDefaults() {
        List<NodePodPlugin> nodes = plugin.nodePlugins("s1", "p", Map.of());
        assertEquals(SlurmClusterPlugin.DEFAULT_NODES, nodes.size());
        assertEquals(Map.of("cpu", "2", "memory", "2Gi"), nodes.get(0).resourceRequests());
        assertEquals(6, SlurmClusterPlugin.purgeMonths(Map.of()));
        assertEquals(3, SlurmClusterPlugin.purgeMonths(Map.of(SlurmClusterPlugin.PURGE_MONTHS, "3")));
    }

    @Test
    void numbersOutsideTheirRangeAreRefusedAndBlankIsAccepted() {
        assertNull(plugin.checkUserParameter(SlurmClusterPlugin.NODES, ""));
        assertNull(plugin.checkUserParameter(SlurmClusterPlugin.NODES, "16"));
        assertNotNull(plugin.checkUserParameter(SlurmClusterPlugin.NODES, "0"));
        assertNotNull(plugin.checkUserParameter(SlurmClusterPlugin.NODES, "17"));
        assertNotNull(plugin.checkUserParameter(SlurmClusterPlugin.NODE_CPUS, "two"));
        assertNotNull(plugin.checkUserParameter(SlurmClusterPlugin.NODE_MEMORY_GIB, "33"));
        assertNull(plugin.checkUserParameter(SlurmClusterPlugin.PURGE_MONTHS, "1"));
        assertNotNull(plugin.checkUserParameter(SlurmClusterPlugin.PURGE_MONTHS, "-1"));
    }

    @Test
    void onlyLoweringTheMonthsOfTheRecordsAsksForConfirmation() {
        assertNotNull(plugin.confirmWhenLowered(SlurmClusterPlugin.PURGE_MONTHS));
        assertNull(plugin.confirmWhenLowered(SlurmClusterPlugin.NODES));
        assertNull(new TerminalPlugin().confirmWhenLowered(SlurmClusterPlugin.PURGE_MONTHS));
    }

    @Test
    void theSessionPodRunsTheTerminalAndSlurmctldSlurmdbdAndMariadbAfterTheSetup() {
        assertTrue(plugin.singleInstance());
        assertTrue(plugin.formsPodGroup());
        assertEquals(8080, plugin.containerPort());
        assertEquals(List.of("bash", "/opt/slurm-cluster/terminal.sh"), plugin.containerCommand());
        assertEquals(List.of("bash", "/opt/slurm-cluster/setup.sh"), plugin.initCommand());
        assertEquals(List.of("slurmctld", "slurmdbd", "mariadb"),
            plugin.extraContainers().stream().map(ExtraContainer::name).toList());
        assertTrue(plugin.writablePaths().contains("/run"), "the containers share /run for the sockets");
        assertEquals("/data", plugin.userDataMountPath());
    }

    @Test
    void aRestoredNodeIsTheSameNodeOfTheSameSession() {
        NodePodPlugin n = plugin.nodePlugin("s1", "pups-slurm-cluster-s1", 2);
        assertEquals("s1-n2", n.nodeSessionId());
        assertNull(new TerminalPlugin().nodePlugin("s1", "p", 1));
        assertTrue(new TerminalPlugin().nodePlugins("s1", "p", Map.of()).isEmpty());
    }
}
