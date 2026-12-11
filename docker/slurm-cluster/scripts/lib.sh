# Sourced by every script of the image. Where the Slurm files are, the user's name in Slurm, and a private passwd/group
# that lists the running uid under that name (the root filesystem is read-only; libnss_wrapper serves the files).
SLURM_DIR=${SLURM_DIR:-/data/.slurm}
export SLURM_CONF=$SLURM_DIR/slurm.conf

# The k8s-pups user id as a Slurm user name: lower case, letters, digits, '_', '.', '-', at most 32 characters.
slurm_user_name() {
  printf '%s' "${PUPS_USER_ID:-pups}" | tr 'A-Z' 'a-z' | tr -c 'a-z0-9_.-' '_' | cut -c1-32
}

# identity <container>: writes the container's own passwd and group to a temporary file and moves it into place, so a
# reader never sees a half-written file (work plan step 4: slurmctld read a passwd that was being rewritten and held
# jobs as nobody). Each container has its own directory: no container rewrites another's file.
identity() {
  local dir=${NSS_ROOT:-/tmp/nss}/$1 u g n
  u=$(id -u); g=$(id -g); n=$(slurm_user_name)
  mkdir -p "$dir"
  awk -F: -v u="$u" -v n="$n" '$3 != u && $1 != n' /etc/passwd > "$dir/passwd.tmp"
  echo "$n:x:$u:$g:k8s-pups user:${HOME:-/data}:/bin/bash" >> "$dir/passwd.tmp"
  awk -F: -v g="$g" -v n="$n" '$3 != g && $1 != n' /etc/group > "$dir/group.tmp"
  echo "$n:x:$g:" >> "$dir/group.tmp"
  mv -f "$dir/passwd.tmp" "$dir/passwd"
  mv -f "$dir/group.tmp" "$dir/group"
  export LD_PRELOAD=/usr/lib/x86_64-linux-gnu/libnss_wrapper.so NSS_WRAPPER_PASSWD=$dir/passwd NSS_WRAPPER_GROUP=$dir/group
}

# write_file <path>: standard input to <path>, through a temporary file and a rename.
write_file() {
  cat > "$1.tmp"
  mv -f "$1.tmp" "$1"
}
