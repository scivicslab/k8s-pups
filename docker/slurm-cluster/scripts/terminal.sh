#!/bin/bash
# The terminal of the card (the tool container): the user's shell, with the Slurm commands and slurm-submit-client,
# in the user's storage. Access is decided by the controller (login and ownership of the session).
set -euo pipefail
. "$(dirname "$0")/lib.sh"
identity terminal
cd "${HOME:-/data}"
exec ttyd -W -p 8080 -t rendererType=dom -t disableLeaveAlert=true -t fontSize=15 \
  bash -c 'cat /opt/slurm-cluster/motd.txt; exec bash -l'
