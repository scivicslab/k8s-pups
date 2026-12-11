package com.scivicslab.k8spups.resource;

import com.scivicslab.k8spups.plugin.ToolPlugin;
import org.junit.jupiter.api.Test;

import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The launch reads a fixed number of a tool's own form fields. A tool with more fields would lose the last ones without a
 * word: the Slurm Cluster's fourth field (the months of job records) was dropped this way on W206 (2026-12-11) while
 * the form only read three.
 */
class FormUserParametersTest {

    @Test
    void everyToolDeclaresNoMoreFieldsThanTheLaunchReads() {
        int tools = 0;
        for (ToolPlugin plugin : ServiceLoader.load(ToolPlugin.class)) {
            tools++;
            assertTrue(plugin.userParameters().size() <= DashboardResource.FORM_USER_PARAMETERS,
                plugin.name() + " declares " + plugin.userParameters().size() + " fields; the launch reads "
                    + DashboardResource.FORM_USER_PARAMETERS);
        }
        assertTrue(tools > 0, "the tools are found through ServiceLoader");
    }
}
