FROM ubuntu:24.04

# Trial image for a per-user Slurm (stage 2 of PerUserSlurmSetupW206_261209_oo01): slurmctld, slurmd, slurmrestd,
# slurmdbd, MariaDB and libnss-wrapper in one image, plus GraalVM CE and slurm-submit-client (stage 4b: the client runs
# the Slurm commands inside the slurmctld Pod, so it is not a separate image). Every container of the trial Pods runs
# a different command.
ARG APT_MIRROR_URL=""
RUN if [ -n "$APT_MIRROR_URL" ]; then \
      rm -f /etc/apt/sources.list.d/ubuntu.sources && \
      echo "deb ${APT_MIRROR_URL}/archive.ubuntu.com/ubuntu noble main restricted universe multiverse" > /etc/apt/sources.list && \
      echo "deb ${APT_MIRROR_URL}/archive.ubuntu.com/ubuntu noble-updates main restricted universe multiverse" >> /etc/apt/sources.list && \
      echo "deb ${APT_MIRROR_URL}/security.ubuntu.com/ubuntu noble-security main restricted universe multiverse" >> /etc/apt/sources.list; \
    fi

RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
      slurm-wlm slurm-wlm-jwt-plugin slurmdbd slurmrestd slurm-client mariadb-server libnss-wrapper ca-certificates curl jq \
 && rm -rf /var/lib/apt/lists/*

ENV LANG=C.UTF-8

# slurm-submit-client (design SlurmSubmitClient_261209_oo01): the JDK the coding standard fixes (GraalVM CE) and the
# jar with its runtime libraries. `client/` is filled from the `target/` of `mvn install` in ~/works/slurm-submit-client
# before the build (client/slurm-submit-client.jar and client/lib/); it is not kept in git.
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
# Run it as: java -cp '/opt/slurm-submit-client/slurm-submit-client.jar:/opt/slurm-submit-client/lib/*' com.scivicslab.slurmsubmit.Main
