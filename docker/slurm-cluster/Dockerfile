FROM ubuntu:24.04

# The image of every Pod of a per-user Slurm cluster of k8s-pups (tool slurm-cluster; design PerUserSlurm_261208_oo01,
# work plan PerUserSlurmSetupW206_261209_oo01 step 5): slurmctld, slurmdbd and MariaDB in the session's Pod next to a
# terminal in the browser (ttyd), slurmd in each compute node Pod. Every container runs another script of
# /opt/slurm-cluster. Derived from docker/slurm-trial without slurmrestd and the JWT plugin: jobs are submitted with the
# Slurm commands inside the session's Pod only (decision 8 of the work plan).
ARG APT_MIRROR_URL=""
RUN if [ -n "$APT_MIRROR_URL" ]; then \
      rm -f /etc/apt/sources.list.d/ubuntu.sources && \
      echo "deb ${APT_MIRROR_URL}/archive.ubuntu.com/ubuntu noble main restricted universe multiverse" > /etc/apt/sources.list && \
      echo "deb ${APT_MIRROR_URL}/archive.ubuntu.com/ubuntu noble-updates main restricted universe multiverse" >> /etc/apt/sources.list && \
      echo "deb ${APT_MIRROR_URL}/security.ubuntu.com/ubuntu noble-security main restricted universe multiverse" >> /etc/apt/sources.list; \
    fi

RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
      slurm-wlm slurmdbd slurm-client mariadb-server libnss-wrapper ttyd \
      ca-certificates curl jq less vim-tiny nano procps tmux \
 && rm -rf /var/lib/apt/lists/*

ENV LANG=C.UTF-8

# slurm-submit-client (design SlurmSubmitClient_261209_oo01) on the JDK the coding standard fixes (GraalVM CE).
# `client/` is filled from the `target/` of `mvn install` in ~/works/slurm-submit-client before the build
# (client/slurm-submit-client.jar and client/lib/); it is not kept in git.
ENV GRAALVM_VERSION=25.0.0
RUN curl -fsSL "https://github.com/graalvm/graalvm-ce-builds/releases/download/jdk-${GRAALVM_VERSION}/graalvm-community-jdk-${GRAALVM_VERSION}_linux-x64_bin.tar.gz" \
      -o /tmp/graalvm.tar.gz \
 && mkdir -p /opt/graalvm \
 && tar -xzf /tmp/graalvm.tar.gz -C /opt/graalvm --strip-components=1 \
 && rm /tmp/graalvm.tar.gz
ENV JAVA_HOME=/opt/graalvm
ENV PATH=${JAVA_HOME}/bin:${PATH}
COPY client/lib/ /opt/slurm-submit-client/lib/
COPY client/slurm-submit-client.jar /opt/slurm-submit-client/slurm-submit-client.jar
COPY scripts/ /opt/slurm-cluster/
RUN chmod 755 /opt/slurm-cluster/*.sh \
 && ln -s /opt/slurm-cluster/slurm-submit-client.sh /usr/local/bin/slurm-submit-client
