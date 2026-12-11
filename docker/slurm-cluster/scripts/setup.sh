#!/bin/bash
# The first step of the session's Pod (init container): the key, slurm.conf and slurmdbd.conf on the user's storage.
# PurgeJobAfter is the months the user chose (SLURM_PURGE_MONTHS); without a choice, the months of the last launch
# (.slurm/purge-months), else 6. The months are kept in .slurm/purge-months for the next launch.
# ctld-addr names this session: the slurmd of the compute nodes wait until it does, so none of them reads the
# configuration of an earlier session.
set -euo pipefail
. "$(dirname "$0")/lib.sh"
D=$SLURM_DIR
mkdir -p "$D/state" "$D/log" "$D/mysql"
rm -f "$D/ctld-addr"
[ -f "$D/slurm.key" ] || ( umask 077; dd if=/dev/urandom of="$D/slurm.key" bs=1024 count=1 2>/dev/null )
[ -s "$D/db-pass" ] || ( umask 077; head -c 48 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | cut -c1-32 > "$D/db-pass" )
chmod 600 "$D/slurm.key" "$D/db-pass"

MONTHS=${SLURM_PURGE_MONTHS:-}
if [ -z "$MONTHS" ] && [ -s "$D/purge-months" ]; then MONTHS=$(cat "$D/purge-months"); fi
MONTHS=${MONTHS:-6}
case "$MONTHS" in
  ''|*[!0-9]*|0) echo "SLURM_PURGE_MONTHS must be a whole number from 1: $MONTHS" >&2; exit 1 ;;
esac

NAME=$(slurm_user_name)
HOST=${POD_NAME:-$(hostname)}
IP=${POD_IP:-$(hostname -i | awk '{print $1}')}

write_file "$D/slurm.conf" <<CONF
ClusterName=pups
SlurmctldHost=${HOST}(${IP})
SlurmUser=${NAME}
SlurmdUser=${NAME}
AuthType=auth/slurm
AuthInfo=socket=/run/slurm/sack.socket
CredType=cred/slurm
StateSaveLocation=${D}/state
SlurmdSpoolDir=/tmp/slurmd
SlurmctldPidFile=/tmp/slurmctld.pid
SlurmdPidFile=/tmp/slurmd.pid
ProctrackType=proctrack/linuxproc
TaskPlugin=task/none
SelectType=select/cons_tres
SelectTypeParameters=CR_Core
MaxJobCount=200000
MaxArraySize=100001
MinJobAge=10
SchedulerParameters=batch_sched_delay=1
MaxNodeCount=64
TreeWidth=65533
ReturnToService=2
JobAcctGatherType=jobacct_gather/linux
AccountingStorageType=accounting_storage/slurmdbd
AccountingStorageHost=localhost
PartitionName=main Nodes=ALL Default=YES MaxTime=INFINITE State=UP
CONF

( umask 077; write_file "$D/slurmdbd.conf" <<CONF
AuthType=auth/slurm
AuthInfo=socket=/run/slurm/sack.socket
DbdHost=localhost
SlurmUser=${NAME}
PidFile=/tmp/slurmdbd.pid
StorageType=accounting_storage/mysql
StorageHost=localhost
StorageUser=slurm
StoragePass=$(cat "$D/db-pass")
StorageLoc=slurm_acct_db
PurgeJobAfter=${MONTHS}months
PurgeStepAfter=1month
CONF
)
chmod 600 "$D/slurmdbd.conf"
printf 'CgroupPlugin=cgroup/v1\nIgnoreSystemd=yes\n' | write_file "$D/cgroup.conf"
echo "$MONTHS" | write_file "$D/purge-months"
# The compute nodes of the earlier sessions are not this cluster's: dynamic nodes register again
rm -f "$D/state/node_state" "$D/state/node_state.old"
echo "${IP} ${PUPS_SESSION_ID:-}" | write_file "$D/ctld-addr"
echo "slurm-cluster setup done: user ${NAME}, PurgeJobAfter=${MONTHS}months, slurmctld ${HOST}(${IP})"
