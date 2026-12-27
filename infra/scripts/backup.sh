#!/usr/bin/env bash
# Scanova backup — everything needed to bring the stack back except the stored
# files themselves (they are in the S3 service, as ciphertext; infra/README.md §4).
#
# Two sets, in folders of their own so that they can be copied to separate
# places. A set alone is useless:
#
#   DIR/main/<time>/   main.dump (main database), vault.snap (OpenBao, encrypted
#                      by the unseal key)
#   DIR/keys/<time>/   keys.dump (key database), env (the .env file),
#                      state.tar.gz (unseal key, recovery shares, internal CA)
#
# Runs while the stack is in use. Started every night by scanova-backup.timer
# (infra/deploy/backup-setup.sh) and before each deploy (infra/deploy/deploy.sh).
# Restore with infra/scripts/restore.sh.

set -Eeuo pipefail
umask 077

# shellcheck source=infra/scripts/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

KEEP_DAYS=7        # deleted data must not live on in backups for longer (§5.4)
KEEP_AT_LEAST=3    # but never remove the newest ones, however old
MIN_FREE_MB=1024   # a full disk stops the database, which is worse than no backup
WITHOUT_VAULT=0
BACKUP_DIR=""

usage() {
	cat <<'USAGE'
Usage: infra/scripts/backup.sh [--dir DIR] [--allow-missing-vault]

  --dir DIR               Where to keep the backups. Default: the server's
                          /opt/scanova/shared/backups, or infra/.state/backups.
  --allow-missing-vault   Succeed without the vault snapshot when its login has
                          not been set up yet (used by the deploy).
USAGE
}

while [[ $# -gt 0 ]]; do
	case "$1" in
	--dir)
		BACKUP_DIR="${2:?--dir needs a value}"
		shift
		;;
	--allow-missing-vault) WITHOUT_VAULT=1 ;;
	-h | --help)
		usage
		exit 0
		;;
	*)
		usage >&2
		die "Unknown option: $1"
		;;
	esac
	shift
done

need_docker
need jq tar sha256sum flock
[[ -f "$ENV_FILE" ]] || die "$ENV_FILE does not exist: nothing to back up."
[[ -n "$BACKUP_DIR" ]] || BACKUP_DIR="$(default_backup_dir)"
resolve_mode ""

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
main="$BACKUP_DIR/main/$stamp"
keys="$BACKUP_DIR/keys/$stamp"

mkdir -p "$BACKUP_DIR/main" "$BACKUP_DIR/keys"
chmod 700 "$BACKUP_DIR" "$BACKUP_DIR/main" "$BACKUP_DIR/keys"

exec 8>"$BACKUP_DIR/.lock"
flock -w 600 8 || die "Another backup has been running for ten minutes."

# Whatever goes wrong, nothing half-written stays behind and looks like a backup.
trap 'rm -rf "$main.partial" "$keys.partial"' EXIT
rm -rf "$BACKUP_DIR"/main/*.partial "$BACKUP_DIR"/keys/*.partial

free_mb="$(df -Pm "$BACKUP_DIR" | awk 'NR == 2 { print $4 }')"
((free_mb >= MIN_FREE_MB)) || die "Only $free_mb MB are free on the disk of $BACKUP_DIR. Nothing was backed up."

service_running postgres || die "The database is not running."
[[ "$(keys_db_location)" == "bundled" ]] ||
	warn "The key database is on another instance and is NOT in this backup. Back it up there."

mkdir "$main.partial" "$keys.partial"

# dump_database NAME FILE — and read its table of contents back: a dump that was
# cut short has none.
dump_database() {
	compose exec -T postgres pg_dump -U postgres -Fc "$1" >"$2"
	compose exec -T postgres pg_restore --list <"$2" >/dev/null || die "The dump of '$1' cannot be read back."
}

# The order matters. Keys are made before the rows they protect, and the vault's
# key versions before the keys they wrap: what is needed to read a set is always
# saved after it, so nothing in the backup can miss its key.
dump_database "$(env_require POSTGRES_DB)" "$main.partial/main.dump"
if [[ "$(keys_db_location)" == "bundled" ]]; then
	dump_database "$(env_require KEYS_POSTGRES_DB)" "$keys.partial/keys.dump"
fi

if [[ -s "$BACKUP_FILE" ]]; then
	token="$(bao_approle_login "$(jq -r .role_id "$BACKUP_FILE")" "$(jq -r .secret_id "$BACKUP_FILE")")" ||
		die "OpenBao refused the backup login in $BACKUP_FILE. Run infra/scripts/bootstrap.sh."
	saved=0
	BAO_TOKEN="$token" bao_cli operator raft snapshot save /dev/stdout >"$main.partial/vault.snap" && saved=1
	bao_revoke_self "$token"
	((saved)) || die "OpenBao did not save its snapshot."
	# A snapshot is a gzip'd tar that lists its own checksums; one cut short fails here.
	tar -tzf "$main.partial/vault.snap" >/dev/null || die "The vault snapshot cannot be read back."
elif ((WITHOUT_VAULT)); then
	warn "No vault snapshot: $BACKUP_FILE does not exist. infra/scripts/bootstrap.sh creates it, with the recovery key shares."
else
	die "No vault snapshot: $BACKUP_FILE does not exist. Run infra/scripts/bootstrap.sh with the recovery key shares."
fi

# downloads/ holds the published app builds: large, public, and made again by CI.
cp "$ENV_FILE" "$keys.partial/env"
tar -czf "$keys.partial/state.tar.gz" --exclude=./downloads --exclude=./backups --exclude=./status -C "$(readlink -f "$STATE_DIR")" .

for set in "$main" "$keys"; do
	(cd "$set.partial" && sha256sum -- * >SHA256SUMS)
	sync -f "$set.partial/SHA256SUMS"
done
mv "$keys.partial" "$keys"
mv "$main.partial" "$main"

# Older ones go once the new one is complete. Names start with the time, so the
# order of names is the order of time. Earlier versions kept <time>.dump files
# in the same folders; they are removed by the same rule.
oldest="$(date -u -d "$KEEP_DAYS days ago" +%Y%m%dT%H%M%SZ)"
for set in main keys; do
	while IFS= read -r name; do
		if [[ "$name" < "$oldest" ]]; then
			rm -rf "${BACKUP_DIR:?}/$set/$name"
		fi
	done < <(find "$BACKUP_DIR/$set" -mindepth 1 -maxdepth 1 -name '[0-9]*Z*' -printf '%f\n' | sort -r | tail -n +$((KEEP_AT_LEAST + 1)))
done

# Only a complete backup in the usual place counts as "the last backup".
if [[ -s "$main/vault.snap" && "$BACKUP_DIR" == "$(default_backup_dir)" ]]; then
	publish_status backup "$(jq -n --arg finishedAt "$(date -u +%Y-%m-%dT%H:%M:%SZ)" \
		--argjson bytes "$(du -sbc "$main" "$keys" | tail -n 1 | cut -f1)" \
		'{finishedAt: $finishedAt, bytes: $bytes}')" || warn "The admin console was not told about this backup."
fi
ok "backup $stamp in $BACKUP_DIR ($(du -shc "$main" "$keys" | tail -n 1 | cut -f1))"
