package com.scivicslab.k8spups.plugin;

/**
 * Tool plugin for Google Antigravity on the Ubuntu MATE remote desktop.
 *
 * The image (docker/antigravity-desktop) is the Remote Desktop image with Antigravity added; Antigravity starts by itself
 * when the desktop session starts, and the user signs in with their own Google account. Everything but the name, the
 * description and the image is that of {@link GuacamolePlugin}.
 */
public class AntigravityPlugin extends GuacamolePlugin {

    @Override
    public String name() {
        return "antigravity";
    }

    @Override
    public String displayName() {
        return "Antigravity";
    }

    @Override
    public String description() {
        return "Google Antigravity on a browser-based Ubuntu MATE desktop. Sign in with your Google account; your prompts and code are sent to Google.";
    }

    @Override
    public String containerImage() {
        return "${REGISTRY}/antigravity-desktop:2.42.0-2612230654";
    }
}
