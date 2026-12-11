package com.scivicslab.k8spups.plugin;

import java.util.List;
import java.util.Map;

/**
 * A container of a session's Pod besides the tool container (see {@link ToolPlugin#extraContainers()}). It runs the
 * tool's image with its own command and resources.
 *
 * @param name     the container name
 * @param command  the command
 * @param requests the resource requests
 * @param limits   the resource limits
 */
public record ExtraContainer(String name, List<String> command, Map<String, String> requests, Map<String, String> limits) {
}
