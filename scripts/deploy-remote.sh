#!/usr/bin/env bash
set -euo pipefail

commit="${1:-}"
[[ "$commit" =~ ^[a-f0-9]{40}$ ]] || { echo 'Expected a full commit SHA.' >&2; exit 1; }
[[ "$(uname -m)" == x86_64 ]] || { echo 'Published application images currently require an x86_64 VPS.' >&2; exit 1; }
deploy_root=/opt/resume-analyser
release_directory="$deploy_root/releases/$commit"

if [[ ! -f "$deploy_root/.env" ]]; then
  echo 'Create /opt/resume-analyser/.env with runtime settings first.' >&2
  exit 1
fi
docker info > /dev/null
docker compose version
mkdir -p "$release_directory"
tar -xzf "$deploy_root/releases/$commit.tar.gz" -C "$release_directory"
# Archives may be extracted with a restrictive SSH umask. These files contain
# public monitoring configuration and must be readable by non-root containers.
# Runtime secrets remain outside the release and keep their restrictive modes.
find "$release_directory/monitoring" -type d -exec chmod 755 {} +
find "$release_directory/monitoring" -type f -exec chmod 644 {} +
chmod 600 "$deploy_root/.env"

export VERSION="sha-$commit"
export BACKEND_IMAGE=bacdepzaiz7/resume-backend
export FRONTEND_IMAGE=bacdepzaiz7/resume-frontend
env_files=(--env-file "$deploy_root/.env")
# Existing VPS keeps JWT_SECRET in backend.env; values never enter the logs.
if [[ -f "$deploy_root/backend.env" ]]; then
  env_files+=(--env-file "$deploy_root/backend.env")
fi
compose=(docker compose --project-name resume-analyser "${env_files[@]}"
  -f "$release_directory/docker-compose.yml"
  -f "$release_directory/docker-compose.production.yml")
"${compose[@]}" config --quiet
"${compose[@]}" pull
if ! "${compose[@]}" up -d --no-build --wait --wait-timeout 240; then
  "${compose[@]}" ps --all
  echo 'Deployment failed health checks. Inspect logs on the VPS; the previous version has not been restored automatically.' >&2
  exit 1
fi
"${compose[@]}" ps
printf '%s\n' "$commit" > "$deploy_root/current-version"
echo "Deployed commit $commit successfully."
