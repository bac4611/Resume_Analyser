#!/usr/bin/env bash
set -euo pipefail

for required in VPS_HOST VPS_USER VPS_SSH_KEY VPS_KNOWN_HOSTS GITHUB_SHA; do
  if [[ -z "${!required:-}" ]]; then
    echo "Missing required configuration: $required" >&2
    exit 1
  fi
done

VPS_PORT="${VPS_PORT:-22}"
[[ "$VPS_HOST" =~ ^[a-zA-Z0-9][a-zA-Z0-9.-]*$ ]] || { echo 'VPS_HOST must be an IPv4 address or hostname.' >&2; exit 1; }
[[ "$VPS_USER" =~ ^[a-z_][a-z0-9_-]*$ ]] || { echo 'Invalid VPS_USER.' >&2; exit 1; }
[[ "$VPS_PORT" =~ ^[0-9]{1,5}$ ]] && (( 10#$VPS_PORT >= 1 && 10#$VPS_PORT <= 65535 )) || { echo 'Invalid VPS_PORT.' >&2; exit 1; }
[[ "$GITHUB_SHA" =~ ^[a-f0-9]{40}$ ]] || { echo 'Invalid commit SHA.' >&2; exit 1; }

umask 077
ssh_directory="$(mktemp -d)"
cleanup() {
  rm -f -- "$ssh_directory/key" "$ssh_directory/known_hosts" "$ssh_directory/release.tar.gz"
  rmdir -- "$ssh_directory"
}
trap cleanup EXIT
printf '%s\n' "$VPS_SSH_KEY" | tr -d '\r' > "$ssh_directory/key"
printf '%s\n' "$VPS_KNOWN_HOSTS" | tr -d '\r' > "$ssh_directory/known_hosts"
unset VPS_SSH_KEY VPS_KNOWN_HOSTS
ssh-keygen -y -P '' -f "$ssh_directory/key" > /dev/null

ssh_options=(
  -i "$ssh_directory/key"
  -o BatchMode=yes
  -o IdentitiesOnly=yes
  -o StrictHostKeyChecking=yes
  -o "UserKnownHostsFile=$ssh_directory/known_hosts"
  -o ConnectTimeout=15
  -o ServerAliveInterval=15
  -o ServerAliveCountMax=4
)
target="$VPS_USER@$VPS_HOST"

# The archive contains configuration only; .env stays on the VPS.
tar -czf "$ssh_directory/release.tar.gz" docker-compose.yml docker-compose.production.yml monitoring scripts/deploy-remote.sh
# Use one authenticated SSH stream instead of separate SSH/SFTP connections.
# Validate the complete archive before publishing it or starting deployment.
# GITHUB_SHA is validated above; all remote paths are fixed and contain no spaces.
archive_path="/opt/resume-analyser/releases/$GITHUB_SHA.tar.gz"
remote_command="set -eu
test -w /opt/resume-analyser
mkdir -p /opt/resume-analyser/releases
cat > $archive_path.part
tar -tzf $archive_path.part > /dev/null
mv -f -- $archive_path.part $archive_path
tar -xOf $archive_path scripts/deploy-remote.sh | bash -s -- $GITHUB_SHA"
ssh "${ssh_options[@]}" -p "$VPS_PORT" "$target" \
  "bash -o pipefail -c '$remote_command'" < "$ssh_directory/release.tar.gz"
