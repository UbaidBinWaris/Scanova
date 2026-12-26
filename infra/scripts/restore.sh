#!/usr/bin/env bash
# Scanova restore — puts a backup made by backup.sh in place of what is there:
# both databases and the vault. The stored files are not part of a backup; they
# stay in the S3 service (infra/README.md §4).
#
# Works on the server itself (after a mistake or damaged data) and on a new
# machine: there, unpack the same release, copy both sets over, and this script
# brings back .env, the unseal key and the certificates first.
#
# Everything written after the backup was made is lost.

set -Eeuo pipefail
umask 077

# shellcheck source=infra/scripts/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

BACKUP_DIR=""
WANTED=""
ASSUME_YES=0

usage() {
	cat <<'USAGE'
Usage: infra/scripts/restore.sh [--dir DIR] [--yes] latest|<time>
       infra/scripts/restore.sh [--dir DIR] --list

  latest | <time>   Which backup, for example 20261226T031500Z.
  --list            Show the backups that are there.
  --dir DIR         The folder that holds main/ and keys/. Default: where
                    backup.sh keeps them.
  --yes             Do not ask for confirmation.
USAGE
}

LIST=0
while [[ $# -gt 0 ]]; do
	case "$1" in
	--dir)
		BACKUP_DIR="${2:?--dir needs a value}"
		shift
		;;
	--list) LIST=1 ;;
	--yes) ASSUME_YES=1 ;;
	-h | --help)
		usage
		exit 0
		;;
	latest | [0-9]*Z) WANTED="$1" ;;
	*)
		usage >&2
		die "Unknown option: $1"
		;;
	esac
	shift
done

need_docker
need jq tar sha256sum openssl
[[ -n "$BACKUP_DIR" ]] || BACKUP_DIR="$(default_backup_dir)"

# Only times that have both sets, complete.
backups() {
	local dir
	for dir in "$BACKUP_DIR"/main/*Z/; do
		dir="$(basename "$dir")"
		[[ -s "$BACKUP_DIR/main/$dir/SHA256SUMS" && -s "$BACKUP_DIR/keys/$dir/SHA256SUMS" ]] && printf '%s\n' "$dir"
	done | sort
}

if ((LIST)); then
	backups
	exit 0
fi
[[ -n "$WANTED" ]] || {
	usage >&2
	die "Say which backup: latest, or a time from --list."
}
[[ "$WANTED" != "latest" ]] || WANTED="$(backups | tail -n 1)"
main="$BACKUP_DIR/main/$WANTED"
keys="$BACKUP_DIR/keys/$WANTED"
[[ -n "$WANTED" && -s "$main/SHA256SUMS" && -s "$keys/SHA256SUMS" ]] || die "No complete backup '$WANTED' in $BACKUP_DIR."
for set in "$main" "$keys"; do
	(cd "$set" && sha256sum --quiet --strict -c SHA256SUMS) || die "$set is damaged: a checksum is wrong."
done
[[ -s "$main/vault.snap" ]] || die "This backup has no vault snapshot, so its documents could not be opened. Choose another one."

unpacked="$(mktemp -d)"
trap 'bao_root_close; rm -rf "$unpacked"' EXIT
# -p: the services read some of these files as another user, so the permissions
# must come back as they were, whatever this script's umask is.
tar -xzpf "$keys/state.tar.gz" -C "$unpacked"

step "Restore the backup of $WANTED"
FRESH=0
if [[ ! -s "$SEAL_KEY_FILE" ]]; then
	FRESH=1
	info "new machine: .env, the unseal key and the certificates come from the backup"
elif ! cmp -s "$SEAL_KEY_FILE" "$unpacked/openbao/seal/unseal.key"; then
	die "The unseal key was changed after this backup. Put the backup's openbao/seal/unseal.key (in keys/$WANTED/state.tar.gz) in place of $SEAL_KEY_FILE and start again."
fi
warn "Both databases and the vault are replaced. Everything written after $WANTED is lost."
if ((!ASSUME_YES)); then
	[[ -t 0 ]] || die "Not restoring without confirmation: no terminal. Use --yes to skip the question."
	read -r -p "   Type 'restore' to go on: " answer
	[[ "$answer" == "restore" ]] || die "Not confirmed. Nothing was changed."
fi

if ((FRESH)); then
	mkdir -p "$(readlink -m "$STATE_DIR")"
	cp -a "$unpacked/." "$STATE_DIR/"
	[[ -s "$ENV_FILE" ]] || install -m 600 "$keys/env" "$ENV_FILE"
fi
resolve_mode ""

step "Data services"
# Nothing may read or write while the data changes underneath.
compose --profile app stop api worker web >/dev/null 2>&1 || true
"$SCRIPTS_DIR/bootstrap.sh" "--$STACK_MODE" --no-qr

step "Vault"
bao_root_open
compose exec -T -e BAO_TOKEN="$BAO_ROOT_TOKEN" openbao bao operator raft snapshot restore -force /dev/stdin <"$main/vault.snap"
# The session belongs to the vault that was just replaced.
BAO_ROOT_TOKEN=""
sleep 3
wait_healthy openbao 120
# The logins and recovery shares that belong to the restored vault.
cp -a "$unpacked/openbao/operator-approle.json" "$OPERATOR_FILE"
[[ ! -s "$unpacked/openbao/backup-approle.json" ]] || cp -a "$unpacked/openbao/backup-approle.json" "$BACKUP_FILE"
if [[ -d "$unpacked/openbao/recovery" ]]; then
	rm -rf "$RECOVERY_DIR"
	cp -a "$unpacked/openbao/recovery" "$RECOVERY_DIR"
fi
ok "the vault is back, with the keys it had then"

step "Databases"
# restore_database DB FILE MIGRATOR MIGRATOR_PASSWORD APP APP_PASSWORD
restore_database() {
	pg_super -d postgres -c "DROP DATABASE IF EXISTS \"$1\" WITH (FORCE)"
	provision_database "$1" "$3" "$4" "$5" "$6"
	compose exec -T postgres pg_restore -U postgres -d "$1" --clean --if-exists --exit-on-error --single-transaction <"$2"
	ok "database '$1'"
}
restore_database "$(env_require POSTGRES_DB)" "$main/main.dump" \
	"$(env_require POSTGRES_MIGRATOR_USER)" "$(env_require POSTGRES_MIGRATOR_PASSWORD)" \
	"$(env_require POSTGRES_APP_USER)" "$(env_require POSTGRES_APP_PASSWORD)"
if [[ "$(keys_db_location)" == "bundled" ]]; then
	[[ -s "$keys/keys.dump" ]] || die "This backup has no key database."
	restore_database "$(env_require KEYS_POSTGRES_DB)" "$keys/keys.dump" \
		"$(env_require KEYS_POSTGRES_MIGRATOR_USER)" "$(env_require KEYS_POSTGRES_MIGRATOR_PASSWORD)" \
		"$(env_require KEYS_POSTGRES_APP_USER)" "$(env_require KEYS_POSTGRES_APP_PASSWORD)"
else
	warn "The key database is on another instance: restore it there."
fi

# Settings of this release that the older vault does not know, and the
# applications' logins if they were rotated since.
"$SCRIPTS_DIR/bootstrap.sh" "--$STACK_MODE" --no-qr

step "Applications"
tag="$(env_get SCANOVA_IMAGE_TAG)"
if docker image inspect "scanova/migrate:$tag" "scanova/api:$tag" "scanova/worker:$tag" "scanova/web:$tag" >/dev/null 2>&1; then
	compose --profile app up -d --no-build --force-recreate api worker web
	wait_healthy api 180
	ok "restored; the apps are running"
else
	ok "restored; deploy a release to start the apps"
fi
