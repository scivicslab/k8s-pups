#!/bin/bash
set -euo pipefail
. "$(dirname "$0")/lib.sh"
identity slurmctld
mkdir -p /run/slurm
until (echo > /dev/tcp/127.0.0.1/6819) 2>/dev/null; do sleep 1; done
exec slurmctld -D -v
