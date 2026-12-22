# The image of the Antigravity card of /pups: the /pups Remote Desktop image (guacamole-desktop, MATE on TigerVNC with
# Guacamole and SLM IME) plus Google Antigravity, the agent app of Google, which a user signs in to with a Google account.
# Built like guacamole-desktop-bio: FROM the desktop image, so its screen, Guacamole and entrypoint are kept as they are.
# Antigravity opens by itself when the session's MATE starts (autostart), and from the menu.
ARG BASE=192.168.5.13:32000/guacamole-desktop:0.1.5-2611030744
FROM ${BASE}
# The Linux x64 tarball that https://antigravity.google/download/?os=linux pointed to on 2026-12-23.
ARG ANTIGRAVITY_BUILD=2.42.0-6194469217894400
ARG ANTIGRAVITY_SHA256=3d676365baf5620584ddd81e14f25b62d6886f8dd75305ec06d2827cbf8987b2
# Libraries that Electron needs, and wmctrl, with which the E2E sees that the window has opened.
RUN apt-get update && \
    apt-get install -y --no-install-recommends libnss3 libgbm1 libasound2t64 libgtk-3-0t64 libxss1 libxkbfile1 \
        libsecret-1-0 wmctrl curl ca-certificates && \
    rm -rf /var/lib/apt/lists/*
RUN curl -fsSL -o /tmp/antigravity.tar.gz \
        "https://storage.googleapis.com/antigravity-public/antigravity-hub/${ANTIGRAVITY_BUILD}/linux-x64/Antigravity.tar.gz" && \
    echo "${ANTIGRAVITY_SHA256}  /tmp/antigravity.tar.gz" | sha256sum -c - && \
    mkdir -p /opt/antigravity && \
    tar -xzf /tmp/antigravity.tar.gz -C /opt/antigravity --strip-components=1 && \
    rm /tmp/antigravity.tar.gz && \
    chmod -R a+rX /opt/antigravity
COPY antigravity /usr/local/bin/antigravity
COPY antigravity.desktop /usr/share/applications/antigravity.desktop
COPY antigravity.desktop /etc/xdg/autostart/antigravity.desktop
RUN chmod 755 /usr/local/bin/antigravity && \
    chmod 644 /usr/share/applications/antigravity.desktop /etc/xdg/autostart/antigravity.desktop
