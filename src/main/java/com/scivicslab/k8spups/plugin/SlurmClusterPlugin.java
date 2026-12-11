package com.scivicslab.k8spups.plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A Slurm cluster of the user's own (design PerUserSlurm_261208_oo01, work plan PerUserSlurmSetupW206_261209_oo01 step 5).
 *
 * <p>The session's Pod runs slurmctld, slurmdbd and MariaDB next to a terminal in the browser (the tool container, ttyd),
 * where the user types {@code sbatch}, {@code squeue}, {@code sacct} and the submit client {@code slurm-submit-client}.
 * The compute nodes are N more Pods ({@link SlurmdNodePlugin}), each running {@code slurmd -Z}. All Pods mount the
 * user's storage at {@code /data}; the Slurm configuration, its key, the state and the accounting database are under
 * {@code /data/.slurm}. Every Pod runs as the same uid; Slurm authenticates with {@code auth/slurm} and the key on the
 * user's storage, so nobody without the user's storage can talk to this Slurm. There is no slurmrestd and no way in from
 * outside the cluster.
 */
public class SlurmClusterPlugin implements ToolPlugin {

    public static final String NAME = "slurm-cluster";
    /** The image of every Pod of the cluster (slurmctld, slurmdbd, MariaDB, the terminal and slurmd). */
    public static final String IMAGE = "${REGISTRY}/slurm-cluster:0.1.0-2612111537";
    static final String DATA = "/data";
    static final String SCRIPTS = "/opt/slurm-cluster/";

    public static final String NODES = "SLURM_NODES";
    public static final String NODE_CPUS = "SLURM_NODE_CPUS";
    public static final String NODE_MEMORY_GIB = "SLURM_NODE_MEMORY_GIB";
    public static final String PURGE_MONTHS = "SLURM_PURGE_MONTHS";

    static final int DEFAULT_NODES = 2;
    static final int MAX_NODES = 16;
    static final int DEFAULT_NODE_CPUS = 2;
    static final int MAX_NODE_CPUS = 8;
    static final int DEFAULT_NODE_MEMORY_GIB = 2;
    static final int MAX_NODE_MEMORY_GIB = 32;
    static final int DEFAULT_PURGE_MONTHS = 6;
    static final int MAX_PURGE_MONTHS = 120;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String displayName() {
        return "Slurm Cluster";
    }

    @Override
    public String description() {
        return "A Slurm cluster of your own: slurmctld with its accounting database and N compute nodes on your storage. "
            + "Submit with sbatch or slurm-submit-client in the terminal of the card; sacct keeps the records.";
    }

    @Override
    public String containerImage() {
        return IMAGE;
    }

    @Override
    public int containerPort() {
        return 8080;
    }

    @Override
    public ConnectionType connectionType() {
        return ConnectionType.HTTP;
    }

    @Override
    public Map<String, String> environmentVariables() {
        return Map.of("HOME", DATA);
    }

    @Override
    public List<String> containerCommand() {
        return List.of("bash", SCRIPTS + "terminal.sh");
    }

    @Override
    public String readinessProbePath() {
        return "/";
    }

    @Override
    public int readinessProbeInitialDelay() {
        return 3;
    }

    /** The terminal, and the submit client and the Slurm commands the user runs in it (step 4b: client up to 78 MiB). */
    @Override
    public Map<String, String> resourceRequests() {
        return Map.of("cpu", "250m", "memory", "512Mi");
    }

    @Override
    public Map<String, String> resourceLimits() {
        return Map.of("cpu", "2", "memory", "2Gi");
    }

    @Override
    public List<String> writablePaths() {
        // /run: the sockets and the "database ready" mark, shared by the containers of the Pod and gone with it
        return List.of("/run");
    }

    @Override
    public String userDataMountPath() {
        return DATA;
    }

    @Override
    public String extraMountsUnder() {
        return DATA;
    }

    @Override
    public boolean singleInstance() {
        return true;
    }

    @Override
    public boolean formsPodGroup() {
        return true;
    }

    @Override
    public List<UserParameter> userParameters() {
        return List.of(
            new UserParameter(NODES, "Compute nodes (1-" + MAX_NODES + ", default " + DEFAULT_NODES + ")",
                String.valueOf(DEFAULT_NODES), false, false),
            new UserParameter(NODE_CPUS, "CPUs per node (1-" + MAX_NODE_CPUS + ", default " + DEFAULT_NODE_CPUS + ")",
                String.valueOf(DEFAULT_NODE_CPUS), false, false),
            new UserParameter(NODE_MEMORY_GIB, "Memory per node in GiB (1-" + MAX_NODE_MEMORY_GIB + ", default "
                + DEFAULT_NODE_MEMORY_GIB + ")", String.valueOf(DEFAULT_NODE_MEMORY_GIB), false, false),
            new UserParameter(PURGE_MONTHS, "Months to keep the job records (1-" + MAX_PURGE_MONTHS + ", default "
                + DEFAULT_PURGE_MONTHS + ")", String.valueOf(DEFAULT_PURGE_MONTHS), false, false));
    }

    @Override
    public String checkUserParameter(String envVarName, String value) {
        if (value == null || value.isBlank()) return null;
        int max = switch (envVarName) {
            case NODES -> MAX_NODES;
            case NODE_CPUS -> MAX_NODE_CPUS;
            case NODE_MEMORY_GIB -> MAX_NODE_MEMORY_GIB;
            case PURGE_MONTHS -> MAX_PURGE_MONTHS;
            default -> -1;
        };
        if (max < 0) return null;
        try {
            int n = Integer.parseInt(value.trim());
            if (n >= 1 && n <= max) return null;
        } catch (NumberFormatException e) {
            // falls through to the refusal
        }
        return envVarName + " must be a whole number from 1 to " + max + ": " + value;
    }

    @Override
    public String confirmWhenLowered(String envVarName) {
        if (!PURGE_MONTHS.equals(envVarName)) return null;
        return "Fewer months than last time: the job records older than that are deleted and cannot be brought back. Launch?";
    }

    /** slurmctld, slurmdbd and MariaDB, sized from the 100,000-task run of step 4b (peaks 380, 16 and 252 MiB). */
    @Override
    public List<ExtraContainer> extraContainers() {
        return List.of(
            new ExtraContainer("slurmctld", List.of("bash", SCRIPTS + "slurmctld.sh"),
                Map.of("cpu", "250m", "memory", "512Mi"), Map.of("cpu", "2", "memory", "2Gi")),
            new ExtraContainer("slurmdbd", List.of("bash", SCRIPTS + "slurmdbd.sh"),
                Map.of("cpu", "50m", "memory", "64Mi"), Map.of("cpu", "500m", "memory", "512Mi")),
            new ExtraContainer("mariadb", List.of("bash", SCRIPTS + "mariadb.sh"),
                Map.of("cpu", "100m", "memory", "512Mi"), Map.of("cpu", "1", "memory", "2Gi")));
    }

    /** Writes slurm.conf, slurmdbd.conf (with the months the user chose) and the key on the user's storage. */
    @Override
    public List<String> initCommand() {
        return List.of("bash", SCRIPTS + "setup.sh");
    }

    @Override
    public List<NodePodPlugin> nodePlugins(String sessionId, String podName, Map<String, String> userParams) {
        int nodes = intParam(userParams, NODES, DEFAULT_NODES);
        int cpus = intParam(userParams, NODE_CPUS, DEFAULT_NODE_CPUS);
        int memoryGib = intParam(userParams, NODE_MEMORY_GIB, DEFAULT_NODE_MEMORY_GIB);
        List<NodePodPlugin> result = new ArrayList<>();
        for (int i = 1; i <= nodes; i++) result.add(new SlurmdNodePlugin(sessionId, podName, i, cpus, memoryGib));
        return result;
    }

    @Override
    public NodePodPlugin nodePlugin(String sessionId, String podName, int index) {
        return new SlurmdNodePlugin(sessionId, podName, index, DEFAULT_NODE_CPUS, DEFAULT_NODE_MEMORY_GIB);
    }

    /** The months of accounting records slurmdbd keeps ({@code PurgeJobAfter}), from the form or the default. */
    public static int purgeMonths(Map<String, String> userParams) {
        return intParam(userParams, PURGE_MONTHS, DEFAULT_PURGE_MONTHS);
    }

    static int intParam(Map<String, String> userParams, String name, int fallback) {
        String v = userParams == null ? null : userParams.get(name);
        if (v == null || v.isBlank()) return fallback;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
