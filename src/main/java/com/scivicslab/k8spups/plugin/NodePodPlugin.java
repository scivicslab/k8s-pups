package com.scivicslab.k8spups.plugin;

/**
 * A Pod of a session besides the session's own Pod (see {@link ToolPlugin#nodePlugins}). It has no Service, no route and
 * no port of its own: nothing outside the session reaches it. It mounts the same storage, datasets and S3 credentials as
 * the session's Pod.
 */
public interface NodePodPlugin extends ToolPlugin {

    /** The session whose Pod this is a node of. */
    String parentSessionId();

    /** The name of the session's own Pod (whose S3 credentials Secret this Pod mounts too). */
    String parentPodName();

    /** The number of the node, from 1. */
    int index();

    /** The session id of the node's own Session actor and of its billing record: {@code <session>-n<index>}. */
    default String nodeSessionId() {
        return nodeSessionId(parentSessionId(), index());
    }

    static String nodeSessionId(String parentSessionId, int index) {
        return parentSessionId + "-n" + index;
    }

    /** A node Pod has no port: no Service, no readiness probe over HTTP. */
    @Override
    default int containerPort() {
        return 0;
    }

    @Override
    default ConnectionType connectionType() {
        return ConnectionType.HTTP;
    }

    @Override
    default boolean formsPodGroup() {
        return true;
    }
}
