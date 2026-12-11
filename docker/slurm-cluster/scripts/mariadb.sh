#!/bin/bash
# The accounting database of the cluster, on the user's storage, reachable only through its socket in the Pod.
set -euo pipefail
. "$(dirname "$0")/lib.sh"
identity mariadb
mkdir -p /run/mysqld
DB=$SLURM_DIR/mysql
if [ ! -d "$DB/mysql" ]; then
  mariadb-install-db --no-defaults --datadir="$DB" --auth-root-authentication-method=normal --skip-test-db
fi
mariadbd --no-defaults --datadir="$DB" --socket=/run/mysqld/mysqld.sock --pid-file=/run/mysqld/mysqld.pid \
  --bind-address=127.0.0.1 --tmpdir=/tmp --skip-name-resolve &
M=$!
until mariadb --no-defaults -S /run/mysqld/mysqld.sock -uroot -e 'select 1' >/dev/null 2>&1; do sleep 1; done
P=$(cat "$SLURM_DIR/db-pass")
mariadb --no-defaults -S /run/mysqld/mysqld.sock -uroot -e "CREATE DATABASE IF NOT EXISTS slurm_acct_db;
  CREATE USER IF NOT EXISTS 'slurm'@'localhost' IDENTIFIED BY '$P';
  ALTER USER 'slurm'@'localhost' IDENTIFIED BY '$P';
  GRANT ALL ON slurm_acct_db.* TO 'slurm'@'localhost';"
touch /run/slurm-db-ready
wait $M
