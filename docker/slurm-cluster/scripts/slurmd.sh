#!/bin/bash
# A compute node: waits until the slurmctld of its own session has written its address (ctld-addr names the session,
# SLURM_CLUSTER_SESSION), then registers as a dynamic node with the CPUs and memory of this Pod.
set -euo pipefail
. "$(dirname "$0")/lib.sh"
identity slurmd
mkdir -p /run/slurm /tmp/slurmd
until [ -s "$SLURM_DIR/ctld-addr" ] && [ "$(awk '{print $2}' "$SLURM_DIR/ctld-addr")" = "${SLURM_CLUSTER_SESSION:-}" ]; do
  sleep 2
done
echo "slurmctld of session ${SLURM_CLUSTER_SESSION}: $(awk '{print $1}' "$SLURM_DIR/ctld-addr")"
MEM=$(( ${SLURM_NODE_MEMORY_GIB:-2} * 1024 - 256 ))
exec slurmd -D -v -Z --conf "CPUs=${SLURM_NODE_CPUS:-2} RealMemory=${MEM}"
