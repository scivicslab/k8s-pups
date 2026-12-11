package com.scivicslab.k8spups.plugin;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Service Provider Interface for tool plugins.
 * Each plugin defines how to create a user Pod for a specific tool.
 * Discovered via ServiceLoader.
 */
public interface ToolPlugin {

    /** Internal name used as identifier (e.g. "chat-ui"). */
    String name();

    /** Human-readable name (e.g. "LLM Coding Agent"). */
    String displayName();

    /** Container image including registry and tag. */
    String containerImage();

    /** Port the tool listens on inside the container. */
    int containerPort();

    /** Whether the tool is accessed via HTTP (Ingress) or VNC (Guacamole). */
    ConnectionType connectionType();

    /** Icon path (relative to static resources root) displayed on the dashboard tool card. */
    default String icon() {
        return "icons/" + name() + ".png";
    }

    /** Short description displayed on the dashboard tool card. */
    default String description() {
        return "";
    }

    /**
     * Who the dashboard offers this tool to and who may start it. Everyone unless the tool says otherwise; a
     * deployment can narrow it further with {@code k8spups.developer-tools}, and never widen it.
     */
    default ToolAudience audience() {
        return ToolAudience.EVERYONE;
    }

    /** Environment variables to inject into the container. */
    default Map<String, String> environmentVariables() {
        return Collections.emptyMap();
    }

    /**
     * Override the container entrypoint (Kubernetes command:).
     * When non-empty, replaces the image's default ENTRYPOINT.
     * Use a shell invocation (e.g. ["/bin/sh", "-c", "..."]) to expand env vars like $PUPS_SESSION_PATH.
     * Default: empty (use image ENTRYPOINT as-is).
     */
    default List<String> containerCommand() {
        return Collections.emptyList();
    }

    /** CPU/memory requests (e.g. "cpu" -> "500m", "memory" -> "1Gi"). */
    default Map<String, String> resourceRequests() {
        return Map.of("cpu", "500m", "memory", "1Gi");
    }

    /** CPU/memory limits. */
    default Map<String, String> resourceLimits() {
        return Map.of("cpu", "2", "memory", "4Gi");
    }

    /** Additional paths that need a writable emptyDir (besides /tmp). */
    default List<String> writablePaths() {
        return Collections.emptyList();
    }

    /**
     * Mount path for the per-user persistent PVC inside the container.
     * If non-null, a PVC named "pups-data-{userId}" is created (if absent)
     * and mounted at this path. The PVC persists across sessions.
     * Return null to skip PVC mounting.
     */
    default String userDataMountPath() {
        return null;
    }

    /**
     * A directory of the user's storage that this tool uses as its own data directory, instead of the root of the storage.
     * The root is the home of the other tools (JupyterLab, the desktop), so a tool that keeps internal files in its data
     * directory (Galaxy: its database, jobs and datasets) would fill their home with them. The directory is created at the
     * start of the Pod. Null (the default): the tool mounts the root of the storage.
     */
    default String userDataSubPath() {
        return null;
    }

    /**
     * The directory under which the extra mounts of the launch form get their default paths: {@code <dir>/groups/<name>},
     * {@code <dir>/datasets/<name>}, {@code <dir>/dataset-files}. A tool whose screen shows only the user's home (JupyterLab,
     * the desktop, the file browser) returns its home, so that the group storage and the datasets are found there and
     * not at a path above it that the tool cannot open. Null (the default): the paths are {@code /groups/<name>} and so on.
     */
    default String extraMountsUnder() {
        return null;
    }

    /**
     * Whether to mount the container's root filesystem as read-only.
     * Default true (secure). Override to false for tools that need to write to system paths
     * (e.g. desktop environments that write to /var/log, /run, /var/lib, etc.).
     */
    default boolean readOnlyRootFilesystem() {
        return true;
    }

    /**
     * UID to run the container process as. Default 1000.
     * Return null to omit runAsUser from the security context (allows the image's default,
     * which may be root for tools that need to manage multiple system services).
     */
    default Long runAsUser() {
        return 1000L;
    }

    /**
     * Whether to enforce non-root execution at the pod level.
     * Default true. Override to false for tools that need to run system services as root
     * (e.g. supervisord managing a desktop environment).
     */
    default boolean runAsNonRoot() {
        return true;
    }

    /**
     * Seccomp profile type for the pod-level security context.
     * Default "RuntimeDefault". Override to "Unconfined" for tools that need
     * syscalls blocked by the default profile (e.g. close_range used by GLib 2.78+
     * on Ubuntu 24.04, which is needed by desktop environments like MATE).
     */
    default String seccompProfileType() {
        return "RuntimeDefault";
    }

    /**
     * Whether to pass the session path through to the container without URL rewriting.
     *
     * false (default): HTTPRoute rewrites /session/{id}/* -> /* before forwarding.
     *   Use this for tools that serve content relative to their own root (e.g. chat-ui).
     *
     * true: HTTPRoute forwards /session/{id}/* as-is without rewriting.
     *   Use this for tools that need to know their own base URL (e.g. JupyterLab).
     *   The env var PUPS_SESSION_PATH=/session/{id}/ is always injected so the tool
     *   can configure itself accordingly.
     */
    default boolean passthroughPath() {
        return false;
    }

    /** In {@link #readinessProbePath()}: replaced by the session path ({@code <prefix>/session/<id>}). */
    String SESSION_PATH_PLACEHOLDER = "{sessionPath}";

    /**
     * HTTP path for the readiness probe on containerPort().
     * Return null (default) to skip the readiness probe.
     * When set, k8s will not route traffic to the pod until this endpoint returns 200, and the dashboard
     * shows no "Open" button before that. A tool that serves under its session path (passthroughPath())
     * writes {@link #SESSION_PATH_PLACEHOLDER} where the session path goes, for example
     * {@code "{sessionPath}/api/version"}.
     */
    default String readinessProbePath() {
        return null;
    }

    /**
     * Initial delay in seconds before the first readiness probe check.
     * Default 10 seconds. Only used when readinessProbePath() is non-null.
     */
    default int readinessProbeInitialDelay() {
        return 10;
    }

    /**
     * Period in seconds between readiness probe checks.
     * Default 2 seconds. Only used when readinessProbePath() is non-null.
     */
    default int readinessProbePeriod() {
        return 2;
    }

    /**
     * Available resource profiles for this tool.
     * Default: single profile using resourceRequests()/resourceLimits().
     * Override to offer multiple sizes (e.g. Light / Standard).
     */
    default List<ResourceProfile> resourceProfiles() {
        return List.of(new ResourceProfile("default", "Default", resourceRequests(), resourceLimits()));
    }

    /**
     * User-provided parameters that are shown as input fields on the dashboard.
     * Each parameter maps to an environment variable injected into the Pod.
     * Values are provided by the user at session start time.
     *
     * @return list of parameter definitions (default: empty)
     */
    default List<UserParameter> userParameters() {
        return Collections.emptyList();
    }

    /**
     * Checks one value the user entered for a parameter in {@link #userParameters()}. The controller calls it before the
     * Pod is created and refuses the launch when it returns a message: a value that reaches the Pod must be one the tool
     * accepts, so the check is the controller's, not the image's. Default: every value is accepted.
     *
     * @param envVarName the {@link UserParameter#envVarName()} of the parameter
     * @param value      what the user entered (not blank)
     * @return null when the value is accepted, otherwise why it is not (for the log, not for the browser)
     */
    default String checkUserParameter(String envVarName, String value) {
        return null;
    }

    /**
     * Whether only one instance per user is allowed.
     * When true, creating a second session for the same user and tool is rejected.
     * Default false (multiple instances allowed).
     */
    default boolean singleInstance() {
        return false;
    }

    /**
     * Additional NFS volumes to mount into the container.
     * Each entry is a {@link NfsVolumeSpec} specifying server, path, mount point, and read-only flag.
     * Default: empty (no additional NFS volumes).
     */
    default List<NfsVolumeSpec> nfsVolumes() {
        return Collections.emptyList();
    }

    /**
     * Whether this plugin runs as a batch job.
     * When true, the session is automatically cleaned up after the Pod
     * completes (exits with code 0). The Pod will not stay alive after
     * the main process finishes.
     * Default: false (long-running interactive session).
     */
    default boolean batchMode() {
        return false;
    }

    /**
     * Linux capabilities to add to the container security context.
     * Applied alongside the "drop ALL" baseline (capabilities are first dropped,
     * then only those listed here are added back).
     * Use for tools that require raw socket access or network control
     * (e.g. nmap needs NET_RAW; network bridge tools need NET_ADMIN).
     * Default: empty (no capabilities restored after dropping ALL).
     */
    default List<String> capabilities() {
        return Collections.emptyList();
    }

    /**
     * The name under which the image of this tool is looked up in the image overrides (the tool-images ConfigMap). A
     * Pod that runs the image of another tool (a compute node of a cluster) names that tool here.
     */
    default String imageName() {
        return name();
    }

    /**
     * A command run once in the session's Pod before its containers start (an init container with the tool's image,
     * environment and mounts). Empty for none.
     */
    default List<String> initCommand() {
        return Collections.emptyList();
    }

    /**
     * Containers of the session's Pod besides the tool container, from the tool's image with the tool container's
     * environment, mounts and security context. They share the Pod's emptyDir volumes with the tool container.
     */
    default List<ExtraContainer> extraContainers() {
        return Collections.emptyList();
    }

    /**
     * The Pods of the session besides its own Pod (for example the compute nodes of a cluster), from what the user typed
     * into the launch form. Each is started, watched, billed and stopped by a Session actor of its own, a child of the
     * session's actor; the session counts as one in the user's list and limit.
     *
     * @param sessionId  the session
     * @param podName    the name of the session's own Pod
     * @param userParams what the user typed, by {@link UserParameter#envVarName()}
     */
    default List<NodePodPlugin> nodePlugins(String sessionId, String podName, Map<String, String> userParams) {
        return Collections.emptyList();
    }

    /**
     * The node Pod number {@code index} of a session, for taking over a running node Pod after a restart of the controller
     * (its sizes are read from the Pod, not from the plugin). Null for a tool without node Pods.
     */
    default NodePodPlugin nodePlugin(String sessionId, String podName, int index) {
        return null;
    }

    /** True when the session's Pods carry the label {@code pod-group=<session>} (all its Pods, own and nodes). */
    default boolean formsPodGroup() {
        return false;
    }

    /**
     * A question to confirm before the launch when the user lowers the value of a field below what the form showed (the
     * value of the last launch); null for none.
     */
    default String confirmWhenLowered(String envVarName) {
        return null;
    }
}
