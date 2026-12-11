package com.scivicslab.k8spups.actor;

import java.util.Optional;
import com.scivicslab.k8spups.k8s.K8sApiClient;
import com.scivicslab.k8spups.plugin.ToolPlugin;
import com.scivicslab.pojoactor.core.ActorRef;
import com.scivicslab.pojoactor.core.ActorSystem;
import com.scivicslab.pojoactor.core.scheduler.Scheduler;

import io.quarkus.runtime.Startup;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.fabric8.kubernetes.api.model.Pod;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Logger;

/**
 * CDI singleton that initializes and owns the POJO-actor ActorSystem.
 * Creates SessionManager and schedules idle timeout checks.
 */
@ApplicationScoped
@Startup
public class K8sPupsActorSystem {

    /** Name the session manager is registered under in the actor system. */
    static final String SESSION_MANAGER_NAME = "session-manager";

    private static final Logger LOG = Logger.getLogger(K8sPupsActorSystem.class.getName());

    /** The S3 access for datasets granted by Visas; empty unless k8spups.passport.s3.enabled is true. */
    private Optional<com.scivicslab.k8spups.passport.S3Access> s3Access = Optional.empty();

    public Optional<com.scivicslab.k8spups.passport.S3Access> s3Access() {
        return s3Access;
    }

    @ConfigProperty(name = "k8spups.user-pods-namespace", defaultValue = "user-pods")
    String userPodsNamespace;

    @ConfigProperty(name = "k8spups.httproute-namespace", defaultValue = "sc-account-bg")
    String httpRouteNamespace;

    @ConfigProperty(name = "k8spups.gateway-names", defaultValue = "sc-account-set1-gateway,sc-account-set2-gateway")
    List<String> gatewayNames;

    @ConfigProperty(name = "k8spups.idle-timeout-minutes", defaultValue = "1440")
    long idleTimeoutMinutes;

    @ConfigProperty(name = "k8spups.max-lifetime-minutes", defaultValue = "10080")
    long maxLifetimeMinutes;

    @ConfigProperty(name = "k8spups.start-timeout-minutes", defaultValue = "15")
    long startTimeoutMinutes;

    @ConfigProperty(name = "k8spups.failed-retention-minutes", defaultValue = "10")
    long failedRetentionMinutes;

    @ConfigProperty(name = "k8spups.max-sessions", defaultValue = "100")
    int maxSessions;

    @ConfigProperty(name = "k8spups.max-sessions-per-user", defaultValue = "2")
    int maxSessionsPerUser;

    @ConfigProperty(name = "k8spups.unlimited-users", defaultValue = "")
    String unlimitedUsersStr;

    @ConfigProperty(name = "k8spups.storage-size-options", defaultValue = "20Gi,50Gi,100Gi,500Gi,1Ti")
    List<String> storageSizeOptions;

    @ConfigProperty(name = "k8spups.default-storage-size", defaultValue = "100Gi")
    String defaultStorageSize;

    @ConfigProperty(name = "k8spups.storage-type-options", defaultValue = "posix,longhorn")
    List<String> storageTypeOptions;

    @ConfigProperty(name = "k8spups.default-storage-type", defaultValue = "posix")
    String defaultStorageType;

    @ConfigProperty(name = "k8spups.session-oidc.issuer")
    String sessionOidcIssuer;

    @ConfigProperty(name = "k8spups.session-oidc.authorization-endpoint")
    String sessionOidcAuthorizationEndpoint;

    @ConfigProperty(name = "k8spups.session-oidc.token-endpoint")
    String sessionOidcTokenEndpoint;

    @ConfigProperty(name = "k8spups.session-oidc.client-id")
    String sessionOidcClientId;

    @ConfigProperty(name = "k8spups.session-oidc.secret-name")
    String sessionOidcSecretName;

    @ConfigProperty(name = "k8spups.session-oidc.jwks-uri")
    String sessionOidcJwksUri;

    @ConfigProperty(name = "k8spups.session-oidc.redirect-base-url", defaultValue = "https://10.0.0.25")
    String sessionOidcRedirectBaseUrl;

    // NFS k8s-dedicated storage config
    @Inject
    com.scivicslab.k8spups.dataset.DatasetRepository datasetRepository;

    @Inject
    com.scivicslab.k8spups.storage.StorageAllocationRepository storageAllocationRepository;

    @Inject
    com.scivicslab.k8spups.usage.PodUsageRepository podUsageRepository;

    // The allocation a user gets at the first login, <type>:<size> (e.g. posix:50Gi); empty = none
    // Empty (unset) is allowed: Quarkus refuses an empty value for a String, so this is Optional
    @ConfigProperty(name = "k8spups.storage.default-allocation")
    Optional<String> defaultAllocation;

    @ConfigProperty(name = "k8spups.posix.nfs-server", defaultValue = "")
    String posixNfsServer;

    @ConfigProperty(name = "k8spups.posix.nfs-base-path", defaultValue = "/Public/k8s-pups-data")
    String posixNfsBasePath;

    @ConfigProperty(name = "k8spups.user-pods.allowed-nodes", defaultValue = "")
    String allowedNodesStr;

    @ConfigProperty(name = "base.path", defaultValue = "/pups")
    String basePath;

    @ConfigProperty(name = "k8spups.controller-namespace", defaultValue = "k8s-pups")
    String controllerNamespace;

    @ConfigProperty(name = "k8spups.enabled-plugins", defaultValue = "")
    String enabledPluginsConfig;

    /**
     * Names of the shared services to show (each described by k8spups.shared-service.<name>.*).
     *
     * <p>Optional, not String with an empty default: a deployment that names no shared services
     * leaves K8SPUPS_SHARED_SERVICES unset, application.properties expands it to an empty value,
     * and SmallRye refuses to convert an empty value to String. The controller then fails to
     * start with "Failed to load config value of type class java.lang.String".</p>
     */
    @ConfigProperty(name = "k8spups.shared-services")
    Optional<String> sharedServicesConfig;

    /** Administrators, by user id. Optional for the same reason as the field above. */
    @ConfigProperty(name = "k8spups.admin-users")
    Optional<String> adminUsers;

    @ConfigProperty(name = "k8spups.admin-roles", defaultValue = "admin")
    String adminRoles;

    /** Developers, by user id. Optional for the same reason as the fields above. */
    @ConfigProperty(name = "k8spups.developer-users")
    Optional<String> developerUsers;

    @ConfigProperty(name = "k8spups.developer-roles", defaultValue = "developer")
    String developerRoles;

    /** Names of the tools this deployment keeps for developers, comma-separated, besides the tools that say so themselves. */
    @ConfigProperty(name = "k8spups.developer-tools")
    Optional<String> developerTools;

    private List<com.scivicslab.k8spups.plugin.SharedService> sharedServices = List.of();

    private ActorSystem actorSystem;
    private Scheduler scheduler;
    private K8sApiClient k8sClient;

    @PostConstruct
    void init() {
        LOG.info("Initializing k8s-pups ActorSystem");

        // Discover tool plugins via ServiceLoader
        Map<String, ToolPlugin> discovered = new LinkedHashMap<>();
        for (ToolPlugin plugin : ServiceLoader.load(ToolPlugin.class)) {
            discovered.put(plugin.name(), plugin);
        }

        // Apply K8SPUPS_ENABLED_PLUGINS: filter and order plugins per deployment.
        // When unset, all discovered plugins are registered in META-INF/services order.
        // When set (comma-separated IDs), only those plugins are registered in that order.
        Map<String, ToolPlugin> plugins = new LinkedHashMap<>();
        if (enabledPluginsConfig.isBlank()) {
            plugins.putAll(discovered);
        } else {
            for (String id : enabledPluginsConfig.split(",")) {
                String trimmed = id.trim();
                if (discovered.containsKey(trimmed)) {
                    plugins.put(trimmed, discovered.get(trimmed));
                } else {
                    LOG.warning("K8SPUPS_ENABLED_PLUGINS: unknown plugin id ignored: " + trimmed);
                }
            }
        }
        plugins.forEach((id, p) ->
            LOG.info("Registered tool plugin: " + id + " (" + p.displayName() + ")"));

        // Shared services: cluster-wide Deployments shown as cards, never as sessions.
        var cfg = org.eclipse.microprofile.config.ConfigProvider.getConfig();
        sharedServices = com.scivicslab.k8spups.plugin.SharedService.allFromConfig(
            sharedServicesConfig.orElse(""), key -> cfg.getOptionalValue(key, String.class));
        sharedServices.forEach(svc ->
            LOG.info("Registered shared service: " + svc.name() + " -> " + svc.clusterUrl()));

        // Create ActorSystem
        actorSystem = new ActorSystem("k8s-pups");

        // Create K8sApiClient
        List<String> allowedNodes = allowedNodesStr.isBlank() ? List.of()
            : Arrays.stream(allowedNodesStr.split(",")).map(String::trim)
                .filter(s -> !s.isEmpty()).toList();

        String controllerUrl = "http://k8s-pups-controller." + controllerNamespace + ".svc:8080" + basePath;

        k8sClient = new K8sApiClient(userPodsNamespace, httpRouteNamespace, gatewayNames,
            sessionOidcIssuer, sessionOidcAuthorizationEndpoint, sessionOidcTokenEndpoint,
            sessionOidcClientId, sessionOidcSecretName, sessionOidcJwksUri,
            sessionOidcRedirectBaseUrl,
            posixNfsServer, posixNfsBasePath,
            allowedNodes,
            basePath,
            controllerUrl);

        // Parse unlimited users list
        Set<String> unlimitedUsers = new HashSet<>();
        for (String u : unlimitedUsersStr.split(",")) {
            String trimmed = u.trim();
            if (!trimmed.isEmpty()) unlimitedUsers.add(trimmed);
        }

        // Dataset entitlement: one actor serializes list changes and view rebuilds
        this.s3Access = com.scivicslab.k8spups.passport.PassportConfig.s3FromConfig(
            org.eclipse.microprofile.config.ConfigProvider.getConfig());
        actorSystem.actorOf(com.scivicslab.k8spups.dataset.DatasetService.ACTOR_NAME,
            new com.scivicslab.k8spups.dataset.DatasetService(datasetRepository, k8sClient,
                com.scivicslab.k8spups.passport.PassportConfig.fromConfig(
                    org.eclipse.microprofile.config.ConfigProvider.getConfig()),
                s3Access));

        // Storage allocation: one actor serializes the changes of a user's storage
        actorSystem.actorOf(com.scivicslab.k8spups.storage.StorageAllocationService.ACTOR_NAME,
            new com.scivicslab.k8spups.storage.StorageAllocationService(storageAllocationRepository, datasetRepository,
                k8sClient, storageTypeOptions,
                com.scivicslab.k8spups.storage.StoragePolicy.parseDefault(defaultAllocation.orElse(""), storageTypeOptions)));

        // Shared settings: one actor serializes saves and the reads of starting sessions
        actorSystem.actorOf(com.scivicslab.k8spups.settings.SettingsService.ACTOR_NAME,
            new com.scivicslab.k8spups.settings.SettingsService(k8sClient, controllerNamespace,
                sharedServices.stream().filter(x -> "gpu-broker".equals(x.name())).findFirst()
                    .map(com.scivicslab.k8spups.plugin.SharedService::clusterUrl).orElse("")));

        // Shared services: one actor serializes Launch and Stop
        actorSystem.actorOf(com.scivicslab.k8spups.k8s.SharedServiceControl.ACTOR_NAME,
            new com.scivicslab.k8spups.k8s.SharedServiceControl(k8sClient));

        // Billing records of the Pods: one actor, so the records of a session are written in the order they happen
        actorSystem.actorOf(com.scivicslab.k8spups.usage.PodUsageService.ACTOR_NAME,
            new com.scivicslab.k8spups.usage.PodUsageService(podUsageRepository));

        // What each session sent to the browser and when its user last used it: one actor, so nothing is shared by threads
        actorSystem.actorOf(SessionEgressMeter.ACTOR_NAME, new SessionEgressMeter());

        // Create SessionManager
        SessionManager manager = new SessionManager(
            k8sClient, plugins, controllerNamespace, maxSessions, maxSessionsPerUser,
            new SessionTimeouts(idleTimeoutMinutes, maxLifetimeMinutes, startTimeoutMinutes, failedRetentionMinutes),
            unlimitedUsers);
        ActorRef<SessionManager> sessionManager = actorSystem.actorOf(SESSION_MANAGER_NAME, manager);

        // Schedule idle timeout checks
        scheduler = new Scheduler();
        scheduler.scheduleAtFixedRate("idle-check", sessionManager,
            sm -> sm.checkIdleSessions(sessionManager), 60, 60, TimeUnit.SECONDS);
        // A session is ready when the Service of its Pod accepts a connection, not when the Pod is Ready
        scheduler.scheduleAtFixedRate("service-reachable-check", sessionManager,
            sm -> sm.confirmServicesReachable(sessionManager), 1, 1, TimeUnit.SECONDS);
        // Access to a dataset can expire; the sessions that still mount it are stopped
        scheduler.scheduleAtFixedRate("dataset-access-check", sessionManager,
            sm -> sm.enforceDatasetAccess(sessionManager), 60, 60, TimeUnit.SECONDS);
        // The S3 credentials of a session expire; they are renewed before, in the Secret its Pod reads
        scheduler.scheduleAtFixedRate("s3-credential-renewal", sessionManager,
            sm -> sm.renewS3Credentials(sessionManager), 60, 60, TimeUnit.SECONDS);
        // Group storage: a member can be removed while a tool of the member mounts it
        scheduler.scheduleAtFixedRate("storage-access-check", sessionManager,
            sm -> sm.enforceStorageAccess(sessionManager), 60, 60, TimeUnit.SECONDS);

        // Clean up any orphaned resources left from a previous controller instance
        reconcileOrphanedResources();

        LOG.info("k8s-pups ActorSystem initialized with " + plugins.size() + " tool plugin(s)");
    }

    @PreDestroy
    void shutdown() {
        LOG.info("Shutting down k8s-pups ActorSystem");
        if (scheduler != null) {
            scheduler.close();
        }
        // Do NOT destroy user sessions (Pods, Services, HTTPRoutes) on shutdown.
        // The new controller instance will adopt them via reconcileOrphanedResources().
        // Destroying them here causes a race condition: the old controller deletes
        // HTTPRoutes that the new controller has already re-created during reconciliation.
        if (actorSystem != null) {
            actorSystem.terminate();
        }
    }

    /** The running node Pods (label {@code parent-session}) by the session they are nodes of. */
    static Map<String, List<Pod>> runningNodePodsBySession(List<Pod> pods) {
        Map<String, List<Pod>> result = new HashMap<>();
        for (Pod pod : pods) {
            Map<String, String> labels = pod.getMetadata().getLabels();
            String parent = labels == null ? null : labels.get(com.scivicslab.k8spups.k8s.K8sApiClient.PARENT_SESSION_LABEL);
            if (parent != null && isRunning(pod)) result.computeIfAbsent(parent, p -> new ArrayList<>()).add(pod);
        }
        return result;
    }

    /** The sessions whose own Pod (not a node Pod) is running. */
    static Set<String> runningSessionPods(List<Pod> pods) {
        Set<String> result = new HashSet<>();
        for (Pod pod : pods) {
            Map<String, String> labels = pod.getMetadata().getLabels();
            if (labels == null || labels.get(com.scivicslab.k8spups.k8s.K8sApiClient.PARENT_SESSION_LABEL) != null) continue;
            if (labels.get("session") != null && isRunning(pod)) result.add(labels.get("session"));
        }
        return result;
    }

    private static boolean isRunning(Pod pod) {
        return pod.getStatus() != null && "Running".equals(pod.getStatus().getPhase());
    }

    private void reconcileOrphanedResources() {
        LOG.info("Starting orphan resource reconciliation...");
        try {
            // Fetch all managed Pods (with full Pod objects for label extraction and status check)
            List<Pod> managedPods = k8sClient.listManagedPods();

            // Collect orphaned session IDs from Services, HTTPRoutes, and SecurityPolicies
            // Runs once at start-up, so the three lists are read one after another.
            List<String> serviceSessionIds = k8sClient.listManagedServiceSessionIds();
            List<String> routeSessionIds = k8sClient.listManagedHTTPRouteSessionIds();
            List<String> securityPolicySessionIds = k8sClient.listManagedSecurityPolicySessionIds();

            // Build set of session IDs that have a Pod
            Set<String> podSessionIds = new HashSet<>();
            for (Pod pod : managedPods) {
                String sid = pod.getMetadata().getLabels().get("session");
                if (sid != null) podSessionIds.add(sid);
            }

            // The node Pods of the sessions (label parent-session) are taken over by their session, not on their own
            Map<String, List<Pod>> runningNodesOf = runningNodePodsBySession(managedPods);
            Set<String> runningSessions = runningSessionPods(managedPods);

            // Restore Running Pods, delete non-Running Pods
            int restored = 0;
            int deleted = 0;
            Set<String> takenOver = new HashSet<>();
            for (Pod pod : managedPods) {
                Map<String, String> labels = pod.getMetadata().getLabels();
                String parentSession = labels.get(com.scivicslab.k8spups.k8s.K8sApiClient.PARENT_SESSION_LABEL);
                if (parentSession != null) {
                    // A node Pod: taken over with its session; deleted when it is not running or its session is gone
                    boolean nodeRunning = pod.getStatus() != null && "Running".equals(pod.getStatus().getPhase());
                    if (nodeRunning && runningSessions.contains(parentSession)) {
                        takenOver.add(labels.get("session"));
                    } else {
                        LOG.info("Deleting node Pod " + pod.getMetadata().getName() + " (session " + parentSession
                            + (nodeRunning ? " is gone)" : " not running)"));
                        try { k8sClient.deletePod(pod.getMetadata().getName()); } catch (Exception e) {
                            LOG.warning("Failed to delete node Pod " + pod.getMetadata().getName() + ": " + e.getMessage());
                        }
                        deleted++;
                    }
                    continue;
                }
                String sessionId = labels.get("session");
                String toolName = labels.get("tool");
                String userLabel = labels.get("user");
                String userId = userLabel == null ? null : com.scivicslab.k8spups.k8s.UserKey.decode(userLabel);
                if (sessionId == null || toolName == null || userId == null) {
                    LOG.warning("Pod missing required labels, deleting: " + pod.getMetadata().getName());
                    try { k8sClient.deleteOrphanedPodBySession(sessionId != null ? sessionId : "unknown"); }
                    catch (Exception e) { LOG.warning("Failed to delete unlabeled pod: " + e.getMessage()); }
                    continue;
                }

                boolean running = pod.getStatus() != null
                    && "Running".equals(pod.getStatus().getPhase());
                if (running) {
                    // Restore this session
                    ActorRef<SessionManager> sessionManager = getSessionManager();
                    List<Pod> nodePods = runningNodesOf.getOrDefault(sessionId, List.of());
                    sessionManager.tell(sm -> sm.restoreSession(sessionManager, sessionId, userId, toolName, pod, nodePods));
                    takenOver.add(sessionId);
                    restored++;
                } else {
                    // Non-running Pod — delete all associated resources
                    LOG.info("Deleting non-running orphaned session: " + sessionId
                        + " (phase=" + (pod.getStatus() != null ? pod.getStatus().getPhase() : "null") + ")");
                    try { k8sClient.deleteHTTPRoute(sessionId); } catch (Exception e) {
                        LOG.warning("Failed to delete orphaned HTTPRoute for " + sessionId + ": " + e.getMessage());
                    }
                    try { k8sClient.deleteSecurityPolicy(sessionId); } catch (Exception e) {
                        LOG.warning("Failed to delete orphaned SecurityPolicy for " + sessionId + ": " + e.getMessage());
                    }
                    try { k8sClient.deleteService("pups-svc-" + sessionId); } catch (Exception e) {
                        LOG.warning("Failed to delete orphaned Service for " + sessionId + ": " + e.getMessage());
                    }
                    try { k8sClient.deleteOrphanedPodBySession(sessionId); } catch (Exception e) {
                        LOG.warning("Failed to delete orphaned Pod for " + sessionId + ": " + e.getMessage());
                    }
                    deleted++;
                }
            }

            // The billing record of a session whose Pod is gone is closed here, at the last time it was seen alive: the
            // Pod ended while no controller was watching it. The sessions just taken over keep their open records.
            // The audit trail gets the stops of those sessions first: they are found by their billing records being open.
            ActorRef<com.scivicslab.k8spups.dataset.DatasetService> datasets = getDatasetManager();
            if (datasets != null) {
                try {
                    int stops = datasets.ask(d -> d.auditStopsOfSessionsEndedUnwatched(takenOver,
                        com.scivicslab.k8spups.usage.PodUsageService.REASON_CONTROLLER_LOST)).get(30, TimeUnit.SECONDS);
                    if (stops > 0) LOG.info("Audit trail: " + stops + " stop(s) of sessions that ended unwatched recorded");
                } catch (Exception e) {
                    LOG.warning("Audit trail: the stops of the sessions that ended unwatched were not recorded: " + e.getMessage());
                }
            }
            ActorRef<com.scivicslab.k8spups.usage.PodUsageService> usage =
                actorSystem.getActor(com.scivicslab.k8spups.usage.PodUsageService.ACTOR_NAME);
            if (usage != null) usage.tell(u -> u.endOpenExcept(takenOver));

            // Clean up orphaned Services/HTTPRoutes/SecurityPolicies that have no corresponding Pod
            Set<String> orphanedNonPodSessions = new HashSet<>();
            orphanedNonPodSessions.addAll(serviceSessionIds);
            orphanedNonPodSessions.addAll(routeSessionIds);
            orphanedNonPodSessions.addAll(securityPolicySessionIds);
            orphanedNonPodSessions.removeAll(podSessionIds);
            for (String sessionId : orphanedNonPodSessions) {
                LOG.info("Deleting orphaned non-pod resources for session: " + sessionId);
                try { k8sClient.deleteHTTPRoute(sessionId); } catch (Exception e) {
                    LOG.warning("Failed to delete orphaned HTTPRoute for " + sessionId + ": " + e.getMessage());
                }
                try { k8sClient.deleteSecurityPolicy(sessionId); } catch (Exception e) {
                    LOG.warning("Failed to delete orphaned SecurityPolicy for " + sessionId + ": " + e.getMessage());
                }
                try { k8sClient.deleteService("pups-svc-" + sessionId); } catch (Exception e) {
                    LOG.warning("Failed to delete orphaned Service for " + sessionId + ": " + e.getMessage());
                }
                deleted++;
            }

            LOG.info("Orphan reconciliation complete: restored=" + restored + ", deleted=" + deleted);
        } catch (Exception e) {
            LOG.warning("Orphan reconciliation failed: " + e.getMessage());
        }
    }

    /** The shared-service-control actor, looked up by name in the actor system. */
    public ActorRef<com.scivicslab.k8spups.k8s.SharedServiceControl> getSharedServiceControl() {
        return actorSystem.getActor(com.scivicslab.k8spups.k8s.SharedServiceControl.ACTOR_NAME);
    }

    /** The settings-manager actor, looked up by name in the actor system. */
    public ActorRef<com.scivicslab.k8spups.settings.SettingsService> getSettingsManager() {
        return actorSystem.getActor(com.scivicslab.k8spups.settings.SettingsService.ACTOR_NAME);
    }

    /** The dataset-manager actor, looked up by name in the actor system. */
    public ActorRef<com.scivicslab.k8spups.dataset.DatasetService> getDatasetManager() {
        return actorSystem.getActor(com.scivicslab.k8spups.dataset.DatasetService.ACTOR_NAME);
    }

    /** The actor that counts what sessions send to the browser, looked up by name in the actor system. */
    public ActorRef<SessionEgressMeter> getEgressMeter() {
        return actorSystem.getActor(SessionEgressMeter.ACTOR_NAME);
    }

    public ActorRef<SessionManager> getSessionManager() {
        return actorSystem.getActor(SESSION_MANAGER_NAME);
    }

    public List<String> getStorageSizeOptions() {
        return storageSizeOptions;
    }

    public String getDefaultStorageSize() {
        return defaultStorageSize;
    }

    /** The actor that holds the storage administrators give to users. */
    public ActorRef<com.scivicslab.k8spups.storage.StorageAllocationService> getStorageAllocations() {
        return actorSystem.getActor(com.scivicslab.k8spups.storage.StorageAllocationService.ACTOR_NAME);
    }

    public List<String> getStorageTypeOptions() {
        return storageTypeOptions;
    }

    public String getDefaultStorageType() {
        return defaultStorageType;
    }

    public K8sApiClient getK8sClient() {
        return k8sClient;
    }

    public List<com.scivicslab.k8spups.plugin.SharedService> getSharedServices() {
        return sharedServices;
    }

    /** The shared service named {@code name}, or null. */
    public com.scivicslab.k8spups.plugin.SharedService getSharedService(String name) {
        for (var svc : sharedServices) {
            if (svc.name().equals(name)) {
                return svc;
            }
        }
        return null;
    }

    /** Whether this user may Launch / Stop shared services (k8spups.admin-users / admin-roles). */
    public boolean isAdmin(String userId, List<String> roles) {
        return com.scivicslab.k8spups.tool.SharedServiceAccess.isAdmin(userId, roles, adminUsers.orElse(""), adminRoles);
    }

    /** Whether the user is a developer: named in {@code k8spups.developer-users}, or holding a role of {@code k8spups.developer-roles}. */
    public boolean isDeveloper(String userId, List<String> roles) {
        return com.scivicslab.k8spups.tool.ToolAudienceAccess.isDeveloper(userId, roles, developerUsers.orElse(""), developerRoles);
    }

    /** Who this deployment offers the tool to: what the tool declares, narrowed to developers by {@code k8spups.developer-tools}. */
    public com.scivicslab.k8spups.plugin.ToolAudience audienceOf(com.scivicslab.k8spups.plugin.ToolPlugin plugin) {
        return com.scivicslab.k8spups.tool.ToolAudienceAccess.effective(plugin.audience(), plugin.name(),
            com.scivicslab.k8spups.tool.ToolAudienceAccess.names(developerTools.orElse("")));
    }

    /** Whether the user may be offered the tool and may start it. Applied where a tool is started, not only in the page. */
    public boolean canUse(com.scivicslab.k8spups.plugin.ToolPlugin plugin, String userId, List<String> roles) {
        return com.scivicslab.k8spups.tool.ToolAudienceAccess.allowed(audienceOf(plugin),
            isAdmin(userId, roles), isDeveloper(userId, roles));
    }

    public String getControllerNamespace() {
        return controllerNamespace;
    }
}
