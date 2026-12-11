package com.scivicslab.k8spups.plugin;

import java.util.List;
import java.util.Map;

/**
 * A compute node of a {@link SlurmClusterPlugin} session: one Pod running {@code slurmd -Z}, which registers itself with
 * the slurmctld of the session once that slurmctld has written its address for this session on the user's storage.
 * Its CPUs and memory are its requests and limits, and slurmd announces the same to Slurm.
 */
public final class SlurmdNodePlugin implements NodePodPlugin {

    public static final String NAME = "slurmd";

    private final String parentSessionId;
    private final String parentPodName;
    private final int index;
    private final int cpus;
    private final int memoryGib;

    public SlurmdNodePlugin(String parentSessionId, String parentPodName, int index, int cpus, int memoryGib) {
        this.parentSessionId = parentSessionId;
        this.parentPodName = parentPodName;
        this.index = index;
        this.cpus = cpus;
        this.memoryGib = memoryGib;
    }

    @Override public String parentSessionId() { return parentSessionId; }
    @Override public String parentPodName() { return parentPodName; }
    @Override public int index() { return index; }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String displayName() {
        return "Slurm compute node " + index;
    }

    @Override
    public String containerImage() {
        return SlurmClusterPlugin.IMAGE;
    }

    @Override
    public String imageName() {
        return SlurmClusterPlugin.NAME;
    }

    @Override
    public Map<String, String> environmentVariables() {
        return Map.of("HOME", SlurmClusterPlugin.DATA, "SLURM_CLUSTER_SESSION", parentSessionId);
    }

    @Override
    public List<String> containerCommand() {
        return List.of("bash", SlurmClusterPlugin.SCRIPTS + "slurmd.sh");
    }

    @Override
    public Map<String, String> resourceRequests() {
        return Map.of("cpu", String.valueOf(cpus), "memory", memoryGib + "Gi");
    }

    @Override
    public Map<String, String> resourceLimits() {
        return resourceRequests();
    }

    @Override
    public List<String> writablePaths() {
        return List.of("/run");
    }

    @Override
    public String userDataMountPath() {
        return SlurmClusterPlugin.DATA;
    }

    @Override
    public String extraMountsUnder() {
        return SlurmClusterPlugin.DATA;
    }
}
