#!/usr/bin/env bash
set -euo pipefail

commit="${1:-}"
[[ "$commit" =~ ^[a-f0-9]{40}$ ]] || { echo 'Expected a full commit SHA.' >&2; exit 1; }
[[ "$(uname -m)" == x86_64 ]] || { echo 'Published application images currently require an x86_64 VPS.' >&2; exit 1; }
deploy_root="$HOME/resume-analyser"
release_directory="$deploy_root/releases/$commit"

if [[ ! -f "$deploy_root/.env" ]]; then
  echo 'Create ~/resume-analyser/.env with JWT_SECRET and GRAFANA_ADMIN_PASSWORD first.' >&2
  exit 1
fi
docker info > /dev/null
docker compose version
mkdir -p "$release_directory"
tar -xzf "$deploy_root/releases/$commit.tar.gz" -C "$release_directory"
chmod 600 "$deploy_root/.env"

export VERSION="sha-$commit"
export BACKEND_IMAGE=bacdepzaiz7/resume-backend
export FRONTEND_IMAGE=bacdepzaiz7/resume-frontend
compose=(docker compose --project-name resume-analyser --env-file "$deploy_root/.env" -f "$release_directory/docker-compose.yml")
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
