FROM ubuntu:24.04

ARG DEBIAN_FRONTEND=noninteractive

# ---- Optional local apt-mirror for faster builds ----
ARG APT_MIRROR_URL=""
RUN if [ -n "$APT_MIRROR_URL" ]; then \
      rm -f /etc/apt/sources.list.d/ubuntu.sources && \
      echo "deb ${APT_MIRROR_URL}/archive.ubuntu.com/ubuntu noble main restricted universe multiverse" > /etc/apt/sources.list && \
      echo "deb ${APT_MIRROR_URL}/archive.ubuntu.com/ubuntu noble-updates main restricted universe multiverse" >> /etc/apt/sources.list && \
      echo "deb ${APT_MIRROR_URL}/archive.ubuntu.com/ubuntu noble-backports main restricted universe multiverse" >> /etc/apt/sources.list && \
      echo "deb ${APT_MIRROR_URL}/security.ubuntu.com/ubuntu noble-security main restricted universe multiverse" >> /etc/apt/sources.list; \
    fi

# ---- Desktop environment + Guacamole deps + Japanese ----
RUN apt-get update && \
    apt-get install -y --no-install-recommends \
        # MATE desktop (core + Ubuntu MATE theming)
        mate-desktop-environment-core \
        mate-terminal \
        caja \
        pluma \
        eom \
        ubuntu-mate-wallpapers \
        ubuntu-mate-themes \
        # Japanese support
        language-pack-ja \
        fonts-noto-cjk \
        fcitx5 \
        fcitx5-mozc \
        fcitx5-config-qt \
        # VNC server
        tigervnc-standalone-server \
        # Guacamole server daemon + VNC client library
        guacd \
        libguac-client-vnc0 \
        # Java runtime for Tomcat
        openjdk-17-jre-headless \
        # WAR extraction
        unzip \
        # Utilities
        dbus-x11 \
        xdg-user-dirs \
        x11-xserver-utils \
        wget \
        curl \
    && rm -rf /var/lib/apt/lists/*

# ---- package-set-3: Development tools, editors, Python, build essentials ----
# Install one by one so a single failure does not block the rest.
COPY package-set-3-names.txt /tmp/package-set-3.txt
RUN apt-get update && \
    total=$(wc -l < /tmp/package-set-3.txt) && \
    n=0 && failed=0 && \
    while IFS= read -r pkg || [ -n "$pkg" ]; do \
        pkg=$(echo "$pkg" | tr -d '[:space:]'); \
        [ -z "$pkg" ] && continue; \
        n=$((n+1)); \
        if apt-get install -y "$pkg" > /dev/null 2>&1; then \
            echo "[${n}/${total}] OK: ${pkg}"; \
        else \
            echo "[${n}/${total}] FAILED: ${pkg}"; \
            failed=$((failed+1)); \
        fi; \
    done < /tmp/package-set-3.txt && \
    echo "package-set-3 done: ${n} attempted, ${failed} failed" && \
    rm -f /tmp/package-set-3.txt && \
    rm -rf /var/lib/apt/lists/*

# ---- package-set-1: R packages (r-cran-* and r-bioc-*) ----
# Installs all available R CRAN and Bioconductor packages one by one.
# This pulls in ~7000 dependencies including C numerical libraries.
# Individual failures are logged but do not block other packages.
RUN apt-get update && \
    apt-cache search '^r-cran-' | awk '{print $1}' | sort > /tmp/r-cran-list.txt && \
    apt-cache search '^r-bioc-' | awk '{print $1}' | sort > /tmp/r-bioc-list.txt && \
    total=$(cat /tmp/r-cran-list.txt /tmp/r-bioc-list.txt | wc -l) && \
    n=0 && failed=0 && \
    for pkg in $(cat /tmp/r-cran-list.txt /tmp/r-bioc-list.txt); do \
        n=$((n+1)); \
        if apt-get install -y --no-install-recommends "$pkg" > /dev/null 2>&1; then \
            echo "[${n}/${total}] OK: ${pkg}"; \
        else \
            echo "[${n}/${total}] FAILED: ${pkg}"; \
            failed=$((failed+1)); \
        fi; \
    done && \
    echo "package-set-1 done: ${n} attempted, ${failed} failed" && \
    rm -f /tmp/r-cran-list.txt /tmp/r-bioc-list.txt && \
    rm -rf /var/lib/apt/lists/*

# ---- package-set-2: Genome / biology / bioinformatics packages ----
# Extracted from https://packages.ubuntu.com/noble/science/ by SciencePackageExtractor
# Install one by one so a single failure does not block the rest.
COPY package-set-2-names.txt /tmp/package-set-2-names.txt
RUN apt-get update && \
    total=$(wc -l < /tmp/package-set-2-names.txt) && \
    n=0 && failed=0 && \
    while IFS= read -r pkg || [ -n "$pkg" ]; do \
        pkg=$(echo "$pkg" | tr -d '[:space:]'); \
        [ -z "$pkg" ] && continue; \
        n=$((n+1)); \
        if apt-get install -y --no-install-recommends "$pkg" > /dev/null 2>&1; then \
            echo "[${n}/${total}] OK: ${pkg}"; \
        else \
            echo "[${n}/${total}] FAILED: ${pkg}"; \
            failed=$((failed+1)); \
        fi; \
    done < /tmp/package-set-2-names.txt && \
    echo "package-set-2 done: ${n} attempted, ${failed} failed" && \
    rm -rf /var/lib/apt/lists/* /tmp/package-set-2-names.txt

# ---- TeX Live (full) ----
RUN apt-get update && \
    apt-get install -y texlive-full texlive-lang-all && \
    rm -rf /var/lib/apt/lists/*

# ---- package-set-4: Desktop applications (Firefox, LibreOffice, GIMP, Inkscape) ----
# Firefox: Ubuntu 24.04 only ships snap; use Mozilla Team PPA for deb package.
# LibreOffice, GIMP, Inkscape: available from default Ubuntu repos.
# software-properties-common is needed for add-apt-repository (used by both Firefox PPA and Apptainer PPA)
RUN apt-get update && \
    apt-get install -y software-properties-common && \
    rm -rf /var/lib/apt/lists/*

RUN add-apt-repository -y ppa:mozillateam/ppa && \
    echo 'Package: firefox*\nPin: release o=LP-PPA-mozillateam\nPin-Priority: 1001' \
        > /etc/apt/preferences.d/mozilla-firefox && \
    apt-get update && \
    apt-get install -y --no-install-recommends \
        firefox \
        libreoffice-writer \
        libreoffice-calc \
        libreoffice-impress \
        libreoffice-l10n-ja \
        gimp \
        inkscape \
    && rm -rf /var/lib/apt/lists/*

# ---- Container runtime: Apptainer (provides singularity compat) + Docker CLI ----
RUN add-apt-repository -y ppa:apptainer/ppa && \
    apt-get update && \
    apt-get install -y apptainer docker.io && \
    rm -rf /var/lib/apt/lists/*

# ---- Japanese locale ----
RUN locale-gen ja_JP.UTF-8 && \
    update-locale LANG=ja_JP.UTF-8

ENV LANG=ja_JP.UTF-8
ENV LANGUAGE=ja_JP:ja
ENV LC_ALL=ja_JP.UTF-8

# ---- Timezone (JST) ----
RUN ln -sf /usr/share/zoneinfo/Asia/Tokyo /etc/localtime && \
    echo "Asia/Tokyo" > /etc/timezone

# ---- Non-root user (UID 1000) ----
# Ubuntu 24.04 already has UID 1000 (ubuntu); rename to user.
RUN usermod -l user ubuntu && \
    groupmod -n user ubuntu && \
    usermod -d /home/user -m user

# ---- Tomcat 9 (tarball; runs as UID 1000) ----
# Guacamole 1.5.x uses javax.servlet (Java EE), which requires Tomcat 9.
# Tomcat 10+ uses jakarta.servlet (Jakarta EE) and is NOT compatible.
ARG TOMCAT_VERSION=9.0.102
RUN wget -q \
        "https://archive.apache.org/dist/tomcat/tomcat-9/v${TOMCAT_VERSION}/bin/apache-tomcat-${TOMCAT_VERSION}.tar.gz" \
        -O /tmp/tomcat.tar.gz && \
    tar -xzf /tmp/tomcat.tar.gz -C /opt && \
    mv /opt/apache-tomcat-${TOMCAT_VERSION} /opt/tomcat && \
    rm -f /tmp/tomcat.tar.gz && \
    rm -rf /opt/tomcat/webapps/*

ENV CATALINA_HOME=/opt/tomcat
ENV JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64

# Increase max HTTP header size to 64KB for OIDC JWT tokens forwarded by Envoy Gateway
RUN sed -i 's|Connector port="8080" protocol="HTTP/1.1"|Connector port="8080" protocol="HTTP/1.1" maxHttpHeaderSize="65536"|' \
    /opt/tomcat/conf/server.xml

# ---- Guacamole web app: extract to directory so we can inject auto-connect page ----
# Version must match Ubuntu 24.04's guacd package (1.5.4)
ARG GUAC_VERSION=1.5.4
RUN mkdir -p /opt/tomcat/webapps/ROOT && \
    wget -q \
        "https://downloads.apache.org/guacamole/${GUAC_VERSION}/binary/guacamole-${GUAC_VERSION}.war" \
        -O /tmp/guacamole.war && \
    unzip -q /tmp/guacamole.war -d /opt/tomcat/webapps/ROOT && \
    rm /tmp/guacamole.war

ENV GUACAMOLE_HOME=/etc/guacamole

# ---- Guacamole configuration + user-mapping (no-password auth) ----
COPY guacamole.properties /etc/guacamole/guacamole.properties
COPY user-mapping.xml /etc/guacamole/user-mapping.xml

# ---- Auto-login: JS file + script tag injection ----
COPY auto-login.js /opt/tomcat/webapps/ROOT/auto-login.js
RUN sed -i 's|</head>|<script src="auto-login.js"></script></head>|' \
    /opt/tomcat/webapps/ROOT/index.html

# ---- Ownership: all files under UID 1000 ----
RUN chown -R user:user /opt/tomcat /etc/guacamole /home/user
# The tool Pod can run as any UID (a007 runs it as the account k8s-pups, UID 30420): let other users read and run Tomcat,
# write its logs, temp and work directories, and write the Guacamole settings that the entrypoint generates.
RUN chmod -R o+rX /opt/tomcat && chmod -R o+rwX /opt/tomcat/logs /opt/tomcat/temp /opt/tomcat/work /etc/guacamole

# ---- fcitx5-slm-ime (the engine and the model) ----
# Tool Pods cannot reach the internet, so the Debian packages of fcitx5-slm-ime (built with dpkg-buildpackage on
# Ubuntu 24.04) are put into the image. Mozc stays installed as the second input method.
COPY fcitx5-slm-ime_*.deb slm-ime-model_*.deb /tmp/debs/
RUN apt-get update && apt-get install -y --no-install-recommends /tmp/debs/*.deb && \
    rm -rf /var/lib/apt/lists/* /tmp/debs

# ---- fcitx5 default profile: SLM IME as default input method, Mozc as the second ----
RUN mkdir -p /etc/skel/.config/fcitx5
COPY fcitx5-profile /etc/skel/.config/fcitx5/profile

# ---- NVIDIA NOCA (the agent and the three control services of this desktop) ----
# The user starts the services with noca-start in a terminal of the desktop and asks the agent with noca run. The agent and
# the services talk over 127.0.0.1 in the Pod, with TLS and a token that noca-start makes; OpenShell is not used
# (plan PupsAgentHarnesses_261222_oo01, N1). The packages are those of controllers/noca-host-setup.sh, without Chromium
# (a Snap on Ubuntu 24.04: Playwright's Chromium is used instead), plus a screenshot tool, xauth, openssl, git and ss.
ARG NOCA_COMMIT=ae9ed5d148dfca28a785139aa37b3e50e23b9c1e
ARG UV_VERSION=0.12.7
RUN apt-get update && apt-get install -y --no-install-recommends \
      git ca-certificates curl openssl lsof iproute2 procps x11-utils x11-xserver-utils dbus-x11 xterm wmctrl xdotool \
      python3-tk python3-dev python3-venv python3-pip python3-gi gir1.2-atspi-2.0 at-spi2-core \
      libnss3 libnspr4 libatk-bridge2.0-0 libatk1.0-0 libatspi2.0-0 libdrm2 libxkbcommon0 libgtk-3-0 libgbm1 libasound2t64 \
      scrot xauth && \
    rm -rf /var/lib/apt/lists/*
# The browser service binds 0.0.0.0 in its code; other Pods of the namespace can reach this Pod, so every 0.0.0.0 in
# launcher.py (the bind and its log message) is changed to 127.0.0.1.
RUN git init -q /opt/noca && \
    git -C /opt/noca fetch -q --depth 1 https://github.com/NVIDIA/NOCA.git ${NOCA_COMMIT} && \
    git -C /opt/noca checkout -q FETCH_HEAD && \
    sed -i 's/0\.0\.0\.0/127.0.0.1/g' /opt/noca/controllers/browser_controller/launcher.py && \
    grep -q 'host="127.0.0.1",' /opt/noca/controllers/browser_controller/launcher.py && \
    ! grep -q '0\.0\.0\.0' /opt/noca/controllers/browser_controller/launcher.py && \
    mkdir -p /opt/noca/controllers/logs && \
    chown -R user:user /opt/noca
# The Python environment of the services, made as the user that runs them. Chromium is put in /opt (the home may be a
# volume) by the next step, as root, with the libraries it needs.
USER user
RUN cd /opt/noca/controllers && \
    HOME=/home/user SKIP_SYSTEM_DEPENDENCIES=1 SKIP_PLAYWRIGHT_BROWSER_INSTALL=1 ./setup.sh && \
    /opt/noca/controllers/venv/bin/python -m playwright --version
USER root
RUN PLAYWRIGHT_BROWSERS_PATH=/opt/noca/ms-playwright /opt/noca/controllers/venv/bin/python -m playwright install --with-deps --no-shell chromium && \
    chmod -R a+rX /opt/noca/ms-playwright && \
    rm -rf /var/lib/apt/lists/*
# The agent (Python 3.12 of Ubuntu, the locked dependencies only).
RUN python3 -m venv /opt/uv && /opt/uv/bin/pip install --no-cache-dir uv==${UV_VERSION} && \
    cd /opt/noca/agent && \
    UV_PYTHON=/usr/bin/python3 UV_PYTHON_DOWNLOADS=never UV_NO_CACHE=1 /opt/uv/bin/uv sync --locked --no-dev && \
    /opt/noca/agent/.venv/bin/noca-agent --help > /dev/null && \
    chmod -R a+rX /opt/noca/agent/.venv
# The services and the agent read the accessibility tree of the desktop (AT-SPI): the toolkits publish it.
RUN printf '[org.gnome.desktop.interface]\ntoolkit-accessibility=true\n\n[org.mate.interface]\naccessibility=true\n' \
      > /usr/share/glib-2.0/schemas/90-noca-accessibility.gschema.override && \
    glib-compile-schemas /usr/share/glib-2.0/schemas
# start.sh reads controllers/.env: noca-start writes it in the home. The logs and PIDs of the services go to controllers/logs.
RUN ln -s /home/user/.noca-run/config.env /opt/noca/controllers/.env && \
    chmod -R a+rwX /opt/noca/controllers/logs
COPY noca-start noca /usr/local/bin/
RUN chmod 755 /usr/local/bin/noca-start /usr/local/bin/noca

# ---- Allow arbitrary UID in sidecar mode ----
# When the desktop container runs as the tool Pod ID (e.g. 1000), it needs to add
# a passwd/group entry so dbus and MATE can resolve the current user.
# readOnlyRootFilesystem=false, so these files are writable at runtime.
RUN chmod 666 /etc/passwd /etc/group

# ---- entrypoints ----
# Main entrypoint: all-in-one mode (single container, no workspace)
COPY entrypoint.sh /usr/local/bin/entrypoint.sh
# Sidecar entrypoints: split mode (workspace with NFS mount)
# - entrypoint-desktop.sh: VNC + MATE only (runs as the tool Pod ID)
# - entrypoint-guacamole.sh: guacd + Tomcat only (runs as UID 1000)
COPY entrypoint-desktop.sh /usr/local/bin/entrypoint-desktop.sh
COPY entrypoint-guacamole.sh /usr/local/bin/entrypoint-guacamole.sh
RUN chmod +x /usr/local/bin/entrypoint.sh \
             /usr/local/bin/entrypoint-desktop.sh \
             /usr/local/bin/entrypoint-guacamole.sh

EXPOSE 8080

# k8s-pups sets readOnlyRootFilesystem=false, runAsUser=1000 for this plugin.
CMD ["/usr/local/bin/entrypoint.sh"]
