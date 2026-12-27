#!/usr/bin/env bash
# Scanova — activates a release on the server. Runs as the `scanova` user,
# started by /opt/scanova/bin/deploy-gate (see infra/deploy/README.md).
#
#   deploy.sh activate <release-id>   configure, back up, build, start, check;
#                                     on failure, switch back to the previous release
#   deploy.sh rollback [<release-id>] re-activate an earlier release (default:
#                                     the one before the current release)
#
# Layout on the server:
#   /opt/scanova/releases/<id>/   code of each release (infra/.state and .env
#                                 are links into shared/)
#   /opt/scanova/current          link to the release that is live
#   /opt/scanova/shared/.env      the one environment file (§4)
#   /opt/scanova/shared/state/    PKI, vault seal/recovery, downloads, status
#   /opt/scanova/shared/backups/  backups, nightly and before each deploy
#   /opt/scanova/shared/deploy.conf, s3.env   written by server-setup.sh (root)
set -euo pipefail

BASE=/opt/scanova
SHARED="$BASE/shared"
RELEASES="$BASE/releases"
KEEP_RELEASES=3
KEEP_BUILD_CACHE=6GB
WANT_FREE_MB=8192
NEED_FREE_MB=4096
HEALTH_TIMEOUT=300

log() { printf '[deploy] %s\n' "$*"; }
fail() {
	printf '[deploy] error: %s\n' "$*" >&2
	exit 1
}

action="${1:-}"
target="${2:-}"

[[ -f "$SHARED/deploy.conf" ]] || fail "$SHARED/deploy.conf is missing: run server-setup.sh as root first."
[[ -f "$SHARED/s3.env" ]] || fail "$SHARED/s3.env is missing: run server-setup.sh as root first."
# shellcheck source=/dev/null
. "$SHARED/deploy.conf"
# shellcheck source=/dev/null
. "$SHARED/s3.env"

# Point a release at the shared environment file and state.
link_shared() {
	local rel="$1"
	ln -sfn "$SHARED/.env" "$rel/.env"
	rm -rf "$rel/infra/.state"
	ln -sfn "$SHARED/state" "$rel/infra/.state"
}

# The production values this server always runs with. Everything else in .env
# (generated secrets, AppRole ids) is kept as bootstrap.sh left it.
configure_env() {
	local rel="$1" tag="$2"
	if [[ ! -s "$SHARED/.env" ]]; then
		install -m 600 "$rel/.env.example" "$SHARED/.env"
		log "created $SHARED/.env from the template"
	fi
	(
		# shellcheck source=infra/scripts/lib.sh
		. "$rel/infra/scripts/lib.sh"
		env_set NODE_ENV production
		env_set SCANOVA_TLS_MODE public
		env_set SCANOVA_PUBLIC_URL "https://$API_HOST"
		env_set SCANOVA_PUBLIC_HOSTS "$API_HOST"
		env_set SCANOVA_SITE_HOST "$SITE_HOST"
		env_set SCANOVA_ADMIN_HOST "$ADMIN_HOST"
		env_set SCANOVA_HTTPS_PORT "$EDGE_PORT"
		env_set SCANOVA_BIND_ADDRESS 127.0.0.1
		env_set SCANOVA_S3_MODE external
		env_set S3_ENDPOINT_INTERNAL "$S3_ENDPOINT_INTERNAL"
		env_set S3_ENDPOINT "http://127.0.0.1:3900"
		env_set S3_REGION "$S3_REGION"
		env_set S3_BUCKET "$S3_BUCKET"
		env_set S3_ACCESS_KEY_ID "$S3_ACCESS_KEY_ID"
		env_set S3_SECRET_ACCESS_KEY "$S3_SECRET_ACCESS_KEY"
		env_set SCANOVA_IMAGE_TAG "$tag"
		# Open sign-up from the app, 2 GB per self-registered account (owner's decision).
		env_set SIGNUP_ENABLED true
		# Documents are English and the worker image installs Tesseract's English pack
		# only; a .env made from an older template still asks for "eng+urd", which
		# would fail every OCR job.
		env_set OCR_LANGUAGES eng
	)
}

# compose.sh of a given release (its compose files, the shared .env).
stack() {
	local rel="$1"
	shift
	(cd "$rel" && infra/scripts/compose.sh "$@")
}

# True when a release contains the web app. Releases from before it do not,
# and a rollback to one of them must keep working.
has_web() { [[ -f "$1/apps/web/Dockerfile" ]]; }

# The AI routers (§11.8), when AI is configured. They hold no model (a few MB
# each); an owner loads the models from the app. Never fails the deploy: the
# app works without AI, and the status in the app says the runtime is down.
start_ai() {
	local rel="$1" provider
	# shellcheck source=infra/scripts/lib.sh
	provider="$(cd "$rel" && . infra/scripts/lib.sh && env_get AI_PROVIDER)"
	[[ "$provider" == "openai-compatible" ]] || return 0
	grep -q -- '--models-preset' "$rel/infra/compose.yaml" || return 0 # releases before router mode
	if stack "$rel" --profile ai up -d ai-chat ai-embed; then
		log "AI routers started (no model in memory until an owner turns AI on)"
	else
		log "WARNING: the AI routers did not start; the app reports AI as unavailable"
	fi
}

# Page clean-up (apps/ai-image), when AI_IMAGE_PROVIDER=gcdrnet in the shared .env.
image_ai_enabled() {
	local rel="$1" provider
	[[ -f "$rel/apps/ai-image/Dockerfile" ]] || return 1 # releases before page clean-up
	# shellcheck source=infra/scripts/lib.sh
	provider="$(cd "$rel" && . infra/scripts/lib.sh && env_get AI_IMAGE_PROVIDER)"
	[[ "$provider" == "gcdrnet" ]]
}

# The page clean-up runtime, with no model in memory until an owner turns it on;
# stopped again once AI_IMAGE_PROVIDER is set back to none. Like start_ai, never
# fails the deploy.
start_image_ai() {
	local rel="$1"
	if ! image_ai_enabled "$rel"; then
		if [[ -f "$rel/apps/ai-image/Dockerfile" ]] && [[ -n "$(stack "$rel" --profile ai-image ps -q ai-image 2>/dev/null)" ]]; then
			stack "$rel" --profile ai-image rm --stop --force ai-image >/dev/null 2>&1 || true
			log "page clean-up runtime stopped (AI_IMAGE_PROVIDER is not gcdrnet)"
		fi
		return 0
	fi
	if docker image inspect "scanova/ai-image:$(basename "$rel")" >/dev/null 2>&1 &&
		stack "$rel" --profile ai-image up -d ai-image; then
		log "page clean-up runtime started (no model in memory until an owner turns it on)"
	else
		log "WARNING: the page clean-up runtime did not start; the app reports it as unavailable"
	fi
}

# The app images, tagged with the release id. Built with `docker build`
# rather than `compose build`: Compose wants buildx 0.17+, Debian ships older.
# Same Dockerfiles and targets as the build sections in infra/compose.yaml. All
# share one build stage (layer cache), so the workspace is compiled once.
build_images() {
	local rel="$1" id="$2"
	(
		cd "$rel"
		docker build --quiet -f apps/api/Dockerfile --target runtime -t "scanova/api:$id" . >/dev/null
		docker build --quiet -f apps/api/Dockerfile --target migrate -t "scanova/migrate:$id" . >/dev/null
		docker build --quiet -f apps/worker/Dockerfile --target runtime -t "scanova/worker:$id" . >/dev/null
		if has_web .; then
			docker build --quiet -f apps/web/Dockerfile --target runtime -t "scanova/web:$id" . >/dev/null
		fi
	)
	log "images built: scanova/{api,migrate,worker$(has_web "$rel" && printf ',web')}:$id"
	# Optional, so a failure here only leaves page clean-up unavailable.
	if image_ai_enabled "$rel"; then
		if (cd "$rel" && docker build --quiet -f apps/ai-image/Dockerfile -t "scanova/ai-image:$id" . >/dev/null); then
			log "image built: scanova/ai-image:$id"
		else
			log "WARNING: the page clean-up image did not build; page clean-up stays unavailable"
		fi
	fi
}

# Databases, vault and keys, before migrations run (infra/scripts/backup.sh). The
# vault's login may be missing when its recovery shares are off the server, which
# must not stop a deploy.
back_up() {
	(cd "$1" && infra/scripts/backup.sh --allow-missing-vault)
	log "backed up before the deploy"
}

# A nightly backup that is not set up, or failed, shows in the log of every deploy.
check_nightly_backup() {
	if ! systemctl is-enabled --quiet scanova-backup.timer 2>/dev/null; then
		log "WARNING: no nightly backup. Once, on the server: sudo bash $BASE/current/infra/deploy/backup-setup.sh"
	elif systemctl is-failed --quiet scanova-backup.service 2>/dev/null; then
		log "WARNING: the last nightly backup FAILED. On the server: systemctl status scanova-backup.service"
	fi
	if ! grep -qE '^SECOND_COPY_KIND=(folder|s3)$' "$SHARED/.env"; then
		log "note: no second copy; everything is on the server's one disk (infra/README.md, chapter 4)"
	elif systemctl is-failed --quiet scanova-second-copy.service 2>/dev/null; then
		log "WARNING: the last second copy FAILED. On the server: systemctl status scanova-second-copy.service"
	elif [[ -z "$(find "$SHARED/backups/.second-copy.json" -mtime -3 2>/dev/null)" ]]; then
		log "WARNING: no second copy in the last three days. On the server: systemctl status scanova-second-copy.service"
	fi
}

free_mb() { df -Pm "$BASE" | awk 'NR == 2 { print $4 }'; }

# A build needs about 3 GB for a moment, and a full disk stops the database of the
# release that is live. So make room first, or change nothing at all.
make_room() {
	if (($(free_mb) < WANT_FREE_MB)); then
		log "only $(free_mb) MB free: clearing Docker's build cache"
		docker builder prune -f >/dev/null 2>&1 || true
	fi
	(($(free_mb) >= NEED_FREE_MB)) ||
		fail "only $(free_mb) MB are free on the server's disk and a deploy needs $NEED_FREE_MB. Nothing was changed. Free some space and deploy again."
}

# True when every service of the app profile came up as it should.
app_healthy() {
	local rel="$1"
	(
		cd "$rel"
		. infra/scripts/lib.sh
		local migrate
		migrate="$(service_container migrate)"
		[[ -n "$migrate" && "$(docker inspect -f '{{.State.ExitCode}}' "$migrate")" == "0" ]] || {
			compose logs --tail 40 migrate >&2 || true
			die "migrations failed"
		}
		wait_healthy api "$HEALTH_TIMEOUT"
		# The container healthcheck only proves the process is up. Readiness also
		# reaches the databases, object storage and the vault: without it a host
		# firewall that cut the API off from storage went unnoticed.
		local waited=0 readiness
		until readiness="$(compose exec -T api node -e "fetch('http://127.0.0.1:3000/api/v1/health/ready').then(async (r) => { process.stdout.write(await r.text()); process.exit(r.ok ? 0 : 1); }, () => process.exit(1))" 2>/dev/null)"; do
			((waited >= 60)) && die "the API is up but cannot reach its data services: ${readiness:-no answer}"
			sleep 5
			waited=$((waited + 5))
		done
		wait_healthy edge 120
		# The web app (member portal, admin console) answers its own health check.
		if has_web .; then
			wait_healthy web 120
		fi
		[[ "$(service_health worker)" == "running" || "$(service_health worker)" == "healthy" ]] || {
			compose logs --tail 40 worker >&2 || true
			die "the worker is not running"
		}
	)
}

switch_current() {
	ln -sfn "$1" "$BASE/current.new"
	mv -T "$BASE/current.new" "$BASE/current"
}

# Start a release whose images may already exist (rollback): build only what is missing.
start_release() {
	local rel="$1" id="$2"
	link_shared "$rel"
	configure_env "$rel" "$id"
	local images=("scanova/api:$id" "scanova/worker:$id" "scanova/migrate:$id")
	if has_web "$rel"; then
		images+=("scanova/web:$id")
	fi
	if image_ai_enabled "$rel"; then
		images+=("scanova/ai-image:$id")
	fi
	if ! docker image inspect "${images[@]}" >/dev/null 2>&1; then
		build_images "$rel" "$id"
	fi
	stack "$rel" --profile app up -d --remove-orphans
}

prune() {
	local current_id old
	current_id="$(basename "$(readlink -f "$BASE/current")")"
	# grep exits 1 when only the current release exists; that is not an error.
	{
		find "$RELEASES" -mindepth 1 -maxdepth 1 -printf '%f\n' | grep -vE '\.partial$' | sort | grep -vx "$current_id" | head -n -$((KEEP_RELEASES - 1)) |
		while read -r old; do
			rm -rf "${RELEASES:?}/$old"
			docker image rm "scanova/api:$old" "scanova/worker:$old" "scanova/migrate:$old" "scanova/web:$old" \
				"scanova/ai-image:$old" >/dev/null 2>&1 || true
		done
	} || true
	docker image prune -f >/dev/null 2>&1 || true
	# Docker never clears its build cache by itself. Unchecked it grew to 22 GB
	# here and nearly filled the disk. The most recently used part stays: it is
	# what keeps the next build short.
	docker builder prune -f --keep-storage "$KEEP_BUILD_CACHE" >/dev/null 2>&1 || true
}

activate() {
	local id="$1" rel="$RELEASES/$1" previous=""
	[[ -d "$rel" ]] || fail "no release $id"
	[[ -e "$BASE/current" ]] && previous="$(readlink -f "$BASE/current")"
	log "activating $id (previous: ${previous:+$(basename "$previous")}${previous:-none})"
	make_room

	link_shared "$rel"
	configure_env "$rel" "$id"
	install -d -m 755 "$SHARED/state/downloads" "$SHARED/state/downloads/android" "$SHARED/state/status"

	# Certificates, data services, vault, credentials. Idempotent.
	(cd "$rel" && infra/scripts/bootstrap.sh --prod --no-qr)
	back_up "$rel"

	log "building and starting the app (images tagged $id)"
	if build_images "$rel" "$id" && stack "$rel" --profile app up -d --remove-orphans && app_healthy "$rel"; then
		switch_current "$rel"
		start_ai "$rel"
		start_image_ai "$rel"
		prune
		check_nightly_backup
		log "live: $id"
		return 0
	fi

	if [[ -n "$previous" && "$previous" != "$rel" ]]; then
		log "the new release is unhealthy: switching back to $(basename "$previous")"
		start_release "$previous" "$(basename "$previous")"
		switch_current "$previous"
		app_healthy "$previous" || log "WARNING: the previous release is not healthy either"
	fi
	fail "release $id was not activated"
}

rollback() {
	local id="$1" rel
	if [[ -z "$id" ]]; then
		id="$(find "$RELEASES" -mindepth 1 -maxdepth 1 -printf '%f\n' | grep -vE '\.partial$' | sort | grep -B1 -x "$(basename "$(readlink -f "$BASE/current")")" | head -n 1)"
		[[ -n "$id" && "$id" != "$(basename "$(readlink -f "$BASE/current")")" ]] || fail "no earlier release to roll back to"
	fi
	rel="$RELEASES/$id"
	[[ -d "$rel" ]] || fail "no release $id"
	log "rolling back to $id"
	start_release "$rel" "$id"
	app_healthy "$rel" || fail "release $id is not healthy"
	switch_current "$rel"
	start_ai "$rel"
	start_image_ai "$rel"
	log "live: $id"
}

# One deploy at a time: a push can start CI while someone deploys by hand, and
# two first-time bootstraps on fresh state must never interleave.
exec 9>"$SHARED/.deploy.lock"
if ! flock -w 1800 9; then
	fail "another deploy has been running for 30 minutes; not starting a second one"
fi

case "$action" in
activate)
	[[ -n "$target" ]] || fail "usage: deploy.sh activate <release-id>"
	activate "$target"
	;;
rollback) rollback "$target" ;;
*) fail "usage: deploy.sh activate <release-id> | rollback [<release-id>]" ;;
esac
