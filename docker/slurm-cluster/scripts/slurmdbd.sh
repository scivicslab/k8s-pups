#!/bin/bash
set -euo pipefail
. "$(dirname "$0")/lib.sh"
identity slurmdbd
mkdir -p /run/slurm
until [ -S /run/mysqld/mysqld.sock ] && [ -f /run/slurm-db-ready ]; do sleep 1; done
exec slurmdbd -D -v
