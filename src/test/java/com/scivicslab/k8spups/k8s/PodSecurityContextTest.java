package com.scivicslab.k8spups.k8s;

import com.scivicslab.k8spups.plugin.ConnectionType;
import com.scivicslab.k8spups.plugin.ToolPlugin;
import io.fabric8.kubernetes.api.model.PodSecurityContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The security context of a tool Pod asks the kubelet to change the group of the volumes only when their root does not
 * have the Pod's group yet, so that it does not walk the whole of the user's storage at every start.
 */
class PodSecurityContextTest {

    private static ToolPlugin plugin() {
        return new ToolPlugin() {
            @Override public String name() { return "galaxy"; }
            @Override public String displayName() { return "Galaxy"; }
            @Override public String containerImage() { return "registry/galaxy:latest"; }
            @Override public int containerPort() { return 8080; }
            @Override public ConnectionType connectionType() { return ConnectionType.HTTP; }
            @Override public Map<String, String> environmentVariables() { return Map.of(); }
        };
    }

    @Test
    void changesTheGroupOnlyWhenTheRootOfTheVolumeDiffers() {
        PodSecurityContext sc = K8sApiClient.podSecurityContext(plugin(), 30420L, 30102L, List.of());
        assertEquals("OnRootMismatch", sc.getFsGroupChangePolicy());
        assertEquals(30102L, sc.getFsGroup());
    }

    @Test
    void keepsTheIdsTheSupplementalGroupsAndTheSeccompProfile() {
        PodSecurityContext sc = K8sApiClient.podSecurityContext(plugin(), 30420L, 30102L, List.of(40001L));
        assertEquals(30420L, sc.getRunAsUser());
        assertEquals(30102L, sc.getRunAsGroup());
        assertTrue(sc.getRunAsNonRoot());
        assertEquals(List.of(40001L), sc.getSupplementalGroups());
        assertEquals(plugin().seccompProfileType(), sc.getSeccompProfile().getType());
    }

    @Test
    void setsNoPolicyWhenThePodRunsAsTheImageDefault() {
        PodSecurityContext sc = K8sApiClient.podSecurityContext(plugin(), null, null, List.of());
        assertNull(sc.getFsGroup());
        assertNull(sc.getFsGroupChangePolicy());
    }
}
