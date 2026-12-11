# Sourced by every script of the image. Where the Slurm files are, the user's name in Slurm, and a private passwd/group
# that lists the running uid under that name (the root filesystem is read-only; libnss_wrapper serves the files).
SLURM_DIR=${SLURM_DIR:-/data/.slurm}
export SLURM_CONF=$SLURM_DIR/slurm.conf

# The k8s-pups user id as a Slurm user name: lower case, letters, digits, '_', '.', '-', at most 32 characters.
slurm_user_name() {
  printf '%s' "${PUPS_USER_ID:-pups}" | tr 'A-Z' 'a-z' | tr -c 'a-z0-9_.-' '_' | cut -c1-32
}

# identity <container>: the passwd and group that list the running uid as the user, at /tmp/nss of the Pod. Every
# container of every Pod of the cluster uses the same path, because a job takes the environment of whoever submitted it
# (NSS_WRAPPER_PASSWD included) to the compute node. Each writer puts the file in place whole: written to a temporary
# file of its own and renamed, so a reader never sees a half-written file (work plan step 4: slurmctld read a passwd
# that was being rewritten in place and held jobs as nobody). All writers write the same content.
identity() {
  local dir=${NSS_ROOT:-/tmp/nss} u g n tp tg
  u=$(id -u); g=$(id -g); n=$(slurm_user_name)
  mkdir -p "$dir"
  tp=$(mktemp "$dir/passwd.$1.XXXXXX"); tg=$(mktemp "$dir/group.$1.XXXXXX")
  awk -F: -v u="$u" -v n="$n" '$3 != u && $1 != n' /etc/passwd > "$tp"
  echo "$n:x:$u:$g:k8s-pups user:${HOME:-/data}:/bin/bash" >> "$tp"
  awk -F: -v g="$g" -v n="$n" '$3 != g && $1 != n' /etc/group > "$tg"
  echo "$n:x:$g:" >> "$tg"
  chmod 644 "$tp" "$tg"
  mv -f "$tp" "$dir/passwd"
  mv -f "$tg" "$dir/group"
  export LD_PRELOAD=/usr/lib/x86_64-linux-gnu/libnss_wrapper.so NSS_WRAPPER_PASSWD=$dir/passwd NSS_WRAPPER_GROUP=$dir/group
}

# write_file <path>: standard input to <path>, through a temporary file and a rename.
write_file() {
  cat > "$1.tmp"
  mv -f "$1.tmp" "$1"
}
