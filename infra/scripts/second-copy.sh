#!/usr/bin/env bash
# Scanova second copy — everything the server holds, encrypted, in another place:
# a folder on another disk (USB, network share) or an S3-compatible storage service.
#
# backup.sh keeps its sets on the server's own disk, and the stored files are not
# in them at all. This copies both, every night after the backup, so that a broken
# disk, a stolen machine or a fire does not take the documents with it.
#
# Everything is encrypted on the server before it leaves (rclone's `crypt`: contents
# with XSalsa20-Poly1305, file names with AES-EME). The place sees sizes and times,
# nothing else. The password is in .env and on the paper that `set-up` shows. Without
# one of the two the copy cannot be read by anybody.
#
# In the place, under scanova-copy/ and with unreadable names:
#
#   files/            the stored files as they are now (already ciphertext by itself)
#   removed/<time>/   files deleted since, for as long as a set that knows them is kept
#   main/<time>/      the sets made by backup.sh, both halves. They may be together
#   keys/<time>/      here because the place cannot open either of them.
#
# Runs with nothing but Docker: rclone comes as a pinned image.

set -Eeuo pipefail
umask 077

# shellcheck source=infra/scripts/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

RCLONE_IMAGE="rclone/rclone:1.76.1@sha256:62dae32d3bf7a5d665b6bdb184ae8a154f94a4ef3481de0172d9f25768166134"
KEEP_DAYS=7       # the same as backup.sh: deleted data must not live on for longer (§5.4)
KEEP_AT_LEAST=3   # but never remove the newest ones, however old
GUARD_FILES=20    # below this many files, a sudden loss is not told from a clean-up
SAMPLE_FILES=20   # stored files that are read back and compared after every run
FOLDER_IN_PLACE="scanova-copy"
MARKER="SCANOVA-SECOND-COPY.txt"
ID_TEXT="Scanova second copy"
NETWORK="scanova-second-copy"

usage() {
	cat <<'USAGE'
Usage: infra/scripts/second-copy.sh COMMAND

  set-up folder DIR [--anyway]   Keep the second copy in DIR, on another disk.
                                 --anyway: even if it is the server's own disk.
  set-up s3                      Keep it in an S3-compatible bucket. Asks for the
                                 address, the bucket and the access key.
  run [--accept-removals]        Bring the copy up to date (every night, by itself).
                                 --accept-removals: even if most files are gone.
  status                         Where it is, when it last worked, what is in it.
  paper                          Show what to write down, password included.
  off                            Stop. What is in the place stays there.

After a disaster, on a new machine (infra/README.md, chapter 4):

  fetch --to DIR [--time TIME] [folder DIR | s3]
                                 Bring the sets back, for restore.sh.
  fetch --list [folder DIR | s3] Show the sets that are there.
  fetch-files [--time TIME]      After restore.sh: bring the stored files back.

Every SECOND_COPY_* setting is read from the environment, then from .env.
USAGE
}

# ── Settings ──────────────────────────────────────────────────────────

# setting NAME — the environment first: a new machine has no .env yet.
setting() {
	local value="${!1:-}"
	[[ -n "$value" ]] || value="$(env_get "$1")"
	printf '%s' "$value"
}

# ask VARIABLE NAME QUESTION [DEFAULT] — from the environment, or at the terminal.
ask() {
	local -n answer="$1"
	local hidden=()
	[[ "$2" != *PASSWORD && "$2" != *SECRET* ]] || hidden=(-s)
	answer="${!2:-}"
	if [[ -z "$answer" ]]; then
		[[ -t 0 ]] || die "$2 is needed (there is no terminal to ask at)."
		read -r "${hidden[@]}" -p "   $3${4:+ [$4]}: " answer
		[[ ${#hidden[@]} -eq 0 ]] || echo
		answer="${answer:-${4:-}}"
	fi
	[[ -n "$answer" ]] || die "$3: nothing was entered."
	[[ "$answer" != *[[:space:]\"\']* || "$2" == *PASSWORD ]] || die "$2 must not contain spaces or quotes."
}

# 160 random bits in letters that survive being written down by hand.
new_password() { head -c 20 /dev/urandom | base32 | tr '[:upper:]' '[:lower:]' | grep -o '....' | paste -sd- -; }

# As typed from paper: capitals, spaces and missing dashes do not matter.
tidy_password() {
	local letters
	letters="$(tr '[:upper:]' '[:lower:]' <<<"$1" | tr -cd 'a-z2-7')"
	[[ ${#letters} -eq 32 ]] || die "The password has 32 letters and digits in eight groups. This one has ${#letters}."
	grep -o '....' <<<"$letters" | paste -sd- -
}

KIND="" FOLDER="" S3_URL="" S3_PLACE_REGION="" S3_PLACE_BUCKET="" S3_PLACE_ID="" S3_PLACE_KEY="" PASSWORD=""

load_settings() {
	KIND="${KIND:-$(setting SECOND_COPY_KIND)}"
	FOLDER="${FOLDER:-$(setting SECOND_COPY_FOLDER)}"
	S3_URL="$(setting SECOND_COPY_S3_ENDPOINT)"
	S3_PLACE_REGION="$(setting SECOND_COPY_S3_REGION)"
	S3_PLACE_BUCKET="$(setting SECOND_COPY_S3_BUCKET)"
	S3_PLACE_ID="$(setting SECOND_COPY_S3_ACCESS_KEY_ID)"
	S3_PLACE_KEY="$(setting SECOND_COPY_S3_SECRET_ACCESS_KEY)"
	PASSWORD="$(setting SECOND_COPY_PASSWORD)"
}

require_set_up() {
	load_settings
	case "$KIND" in
	folder) [[ -n "$FOLDER" ]] || die "SECOND_COPY_FOLDER is empty in $ENV_FILE." ;;
	s3) [[ -n "$S3_URL" && -n "$S3_PLACE_BUCKET" && -n "$S3_PLACE_ID" && -n "$S3_PLACE_KEY" ]] ||
		die "The SECOND_COPY_S3_* settings in $ENV_FILE are not complete." ;;
	"") die "There is no second copy yet. Set it up with: infra/scripts/second-copy.sh set-up folder DIR (or: s3)" ;;
	*) die "SECOND_COPY_KIND must be folder or s3." ;;
	esac
	[[ -n "$PASSWORD" ]] || die "SECOND_COPY_PASSWORD is empty in $ENV_FILE."
}

ask_s3() {
	ask S3_URL SECOND_COPY_S3_ENDPOINT "Address of the storage service, starting with https://"
	[[ "$S3_URL" =~ ^https?://[^/]+/?$ ]] || die "The address must look like https://s3.example.com."
	[[ "$S3_URL" == https://* ]] || warn "Not https: others on the way see that something is stored there (never what)."
	ask S3_PLACE_REGION SECOND_COPY_S3_REGION "Region" "auto"
	ask S3_PLACE_BUCKET SECOND_COPY_S3_BUCKET "Bucket (it must exist and be used for nothing else)"
	ask S3_PLACE_ID SECOND_COPY_S3_ACCESS_KEY_ID "Access key id"
	ask S3_PLACE_KEY SECOND_COPY_S3_SECRET_ACCESS_KEY "Secret access key"
}

# ── rclone, in a container ────────────────────────────────────────────

RUN_OPTIONS=()   # mounts and networks of this run
PLACE=""         # the place as rclone addresses it

# tool ARGS… — rclone as this user, without rights, without a disk of its own. All
# settings travel in the environment: nothing secret is in a process list.
tool() { fed_tool "$@" </dev/null; }

# The same for the commands that read something. Only they get the input: in a loop
# over a list, any other command would swallow the rest of the list.
fed_tool() {
	local name variables=()
	while IFS= read -r name; do
		variables+=(-e "$name")
	done < <(compgen -e | grep '^RCLONE_')
	docker run --rm -i --user "$(id -u):$(id -g)" --read-only --cap-drop ALL \
		--security-opt no-new-privileges:true --pids-limit 256 --memory 768m --memory-swap 768m \
		--cpu-shares 256 --log-driver none --tmpfs /tmp \
		"${RUN_OPTIONS[@]}" "${variables[@]}" "$RCLONE_IMAGE" "$@"
}

mount_option() { # SOURCE TARGET [readonly]
	[[ "$1" != *,* ]] || die "The folder name must not contain a comma: $1"
	RUN_OPTIONS+=(--mount "type=bind,source=$1,target=$2${3:+,$3}")
}

prepare_tool() {
	export RCLONE_CONFIG=notfound RCLONE_LOG_LEVEL=ERROR RCLONE_CACHE_DIR=/tmp
	export RCLONE_TRANSFERS=4 RCLONE_CHECKERS=8 RCLONE_FAST_LIST=true RCLONE_RETRIES=3
	docker image inspect "$RCLONE_IMAGE" >/dev/null 2>&1 || {
		info "fetching the copy tool (rclone, once)"
		docker pull --quiet "$RCLONE_IMAGE" >/dev/null || die "Could not download $RCLONE_IMAGE."
	}
}

# The place, and `copy:` as the encrypted view of it.
open_place() {
	prepare_tool
	case "$KIND" in
	folder)
		[[ -d "$FOLDER" ]] || die "$FOLDER is not there. Is the disk connected?"
		mount_option "$FOLDER" /place
		PLACE="/place"
		;;
	s3)
		docker network inspect "$NETWORK" >/dev/null 2>&1 || docker network create "$NETWORK" >/dev/null
		RUN_OPTIONS+=(--network "$NETWORK")
		export RCLONE_CONFIG_PLACE_TYPE=s3 RCLONE_CONFIG_PLACE_PROVIDER=Other
		export RCLONE_CONFIG_PLACE_NO_CHECK_BUCKET=true
		export RCLONE_CONFIG_PLACE_ENDPOINT="${S3_URL%/}" RCLONE_CONFIG_PLACE_REGION="$S3_PLACE_REGION"
		export RCLONE_CONFIG_PLACE_ACCESS_KEY_ID="$S3_PLACE_ID"
		export RCLONE_CONFIG_PLACE_SECRET_ACCESS_KEY="$S3_PLACE_KEY"
		PLACE="place:$S3_PLACE_BUCKET"
		;;
	esac
	open_copy
}

open_copy() {
	export RCLONE_CONFIG_COPY_TYPE=crypt RCLONE_CONFIG_COPY_REMOTE="$PLACE/$FOLDER_IN_PLACE"
	RCLONE_CONFIG_COPY_PASSWORD="$(printf '%s' "$PASSWORD" |
		docker run --rm -i --network none --read-only --cap-drop ALL "$RCLONE_IMAGE" obscure -)"
	export RCLONE_CONFIG_COPY_PASSWORD
}

# The bucket with the stored files, on the network the api and the worker reach it by.
open_files() {
	resolve_mode ""
	docker network inspect "${COMPOSE_PROJECT}_s3_net" >/dev/null 2>&1 ||
		die "Scanova's network does not exist: the stack was never started here."
	RUN_OPTIONS+=(--network "${COMPOSE_PROJECT}_s3_net")
	RCLONE_CONFIG_FILES_ENDPOINT="$(env_get S3_ENDPOINT_INTERNAL)"
	RCLONE_CONFIG_FILES_REGION="$(env_require S3_REGION)"
	RCLONE_CONFIG_FILES_ACCESS_KEY_ID="$(env_require S3_ACCESS_KEY_ID)"
	RCLONE_CONFIG_FILES_SECRET_ACCESS_KEY="$(env_require S3_SECRET_ACCESS_KEY)"
	export RCLONE_CONFIG_FILES_ENDPOINT="${RCLONE_CONFIG_FILES_ENDPOINT:-http://garage:3900}"
	export RCLONE_CONFIG_FILES_REGION RCLONE_CONFIG_FILES_ACCESS_KEY_ID RCLONE_CONFIG_FILES_SECRET_ACCESS_KEY
	export RCLONE_CONFIG_FILES_TYPE=s3 RCLONE_CONFIG_FILES_PROVIDER=Other RCLONE_CONFIG_FILES_NO_CHECK_BUCKET=true
	FILES="files:$(env_require S3_BUCKET)"
}

# File names are encrypted with the password, so this file is only found with the
# right one, and never in an empty mount point whose disk is not connected.
recognised() { [[ "$(tool cat copy:scanova.id 2>/dev/null || true)" == "$ID_TEXT" ]]; }

require_recognised() {
	recognised && return 0
	# rclone reports why a command failed as a notice, not as an error. "Not found" is
	# what a wrong password looks like, and says nothing that the message below does not.
	local reason
	reason="$(RCLONE_LOG_LEVEL=NOTICE tool cat copy:scanova.id 2>&1 >/dev/null |
		sed -n 's/^.*NOTICE: //p' | grep -v 'not found' | tail -n 1 | cut -c1-300 || true)"
	[[ -z "$reason" ]] || info "the copy tool says: $reason"
	die "This is not the second copy that was set up: the disk is not connected, the address is another one, or the password is wrong. Nothing was changed."
}

# A folder in the place exists from its first file on; before that is no error.
not_yet_there() { grep -v 'directory not found' >&2 || true; }

# list_times FOLDER — the names in it that are times, oldest first.
list_times() {
	local names status=0
	names="$(tool lsf --dirs-only "copy:$1" 2> >(not_yet_there))" || status=$?
	# 3: the folder does not exist yet.
	[[ $status -eq 0 || $status -eq 3 ]] || die "Could not read the second copy."
	tr -d / <<<"$names" | grep -E '^[0-9]{8}T[0-9]{6}Z$' | sort || true
}

# The sets of which both halves are there, oldest first. One after the other: the
# network of the stored files has five addresses, and the services need three.
list_sets() {
	local main keys
	main="$(list_times main)"
	keys="$(list_times keys)"
	comm -12 <(printf '%s\n' "$main") <(printf '%s\n' "$keys") | grep . || true
}

# count_files REMOTE — "<files> <bytes>"
count_files() {
	local size status=0
	size="$(tool size --json "$1" 2> >(not_yet_there))" || status=$?
	if [[ $status -eq 3 ]]; then
		echo "0 0"
		return 0
	fi
	[[ $status -eq 0 ]] || die "Could not list ${1%%:*}."
	jq -r '"\(.count) \(.bytes)"' <<<"$size"
}

human() { numfmt --to=iec --suffix=B "$1"; }

# ── set-up ────────────────────────────────────────────────────────────

# The physical disks under a path; nothing for a network share.
disks_of() {
	local device
	device="$(findmnt -nvo SOURCE -T "$1" 2>/dev/null | head -n 1)" || true
	[[ "$device" == /dev/* ]] || return 0
	lsblk -nrso NAME,TYPE "$device" 2>/dev/null | awk '$2 == "disk" { print $1 }' | sort -u
}

check_folder() {
	[[ "$FOLDER" == /* ]] || die "Give the folder with its full path, for example /mnt/usb/scanova."
	[[ -d "$FOLDER" ]] || die "$FOLDER does not exist. Connect the disk, create the folder and try again."
	[[ -w "$FOLDER" ]] || die "$(id -un) may not write to $FOLDER. As root: chown $(id -un): '$FOLDER'"
	FOLDER="$(readlink -f "$FOLDER")"
	local problem=""
	if [[ "$(findmnt -no FSTYPE -T "$FOLDER")" =~ ^(tmpfs|ramfs|overlay)$ ]]; then
		problem="$FOLDER is in memory and gone after a restart."
	elif [[ -n "$(comm -12 <(disks_of "$FOLDER") <(disks_of "$(readlink -f "$STATE_DIR")"))" ]]; then
		problem="$FOLDER is on the server's own disk. If that disk breaks, both copies are gone."
	fi
	[[ -n "$problem" ]] || return 0
	((ANYWAY)) || die "$problem Choose another disk (or add --anyway)."
	warn "$problem"
}

marker_text() {
	cat <<TEXT
This is the second copy of a Scanova server: documents, databases and keys.
Everything in "$FOLDER_IN_PLACE" is encrypted, and so are the names. Do not rename,
move or delete anything in it.

To get the documents back you need the password that was written down when this
copy was set up. Unpack Scanova on a new machine and follow "After a disaster"
in infra/README.md, chapter 4. The first command is:

  infra/scripts/second-copy.sh fetch --to DIR folder|s3
TEXT
}

paper() {
	step "Write this down"
	echo
	echo "   Scanova, second copy, $(date +%Y-%m-%d)"
	echo
	if [[ "$KIND" == "folder" ]]; then
		echo "   Place         the disk that is $FOLDER on the server"
	else
		echo "   Place         $S3_URL"
		echo "   Region        ${S3_PLACE_REGION:-auto}"
		echo "   Bucket        $S3_PLACE_BUCKET"
		echo "   Access key    $S3_PLACE_ID"
		echo "   Secret key    $S3_PLACE_KEY"
	fi
	echo "   Password      $PASSWORD"
	echo
	echo "   Keep it on paper or in a password manager: not only on the server, and"
	echo "   not next to the copy. If the server and this password are both gone,"
	echo "   nobody can open the copy, and that cannot be changed afterwards."
}

command_set_up() {
	[[ -f "$ENV_FILE" ]] || die "$ENV_FILE does not exist. Run infra/scripts/bootstrap.sh first."
	need findmnt lsblk base32 numfmt
	step "Second copy"
	case "$KIND" in
	folder) check_folder ;;
	s3) ask_s3 ;;
	*) die "Say where: set-up folder DIR, or set-up s3." ;;
	esac
	PASSWORD="$(setting SECOND_COPY_PASSWORD)"
	[[ -n "$PASSWORD" ]] || PASSWORD="$(new_password)"
	open_place

	local there
	there="$(tool lsf --max-depth 1 "$PLACE")" || die "The place cannot be read. Check the address, the bucket and the access key."
	if grep -qx "$FOLDER_IN_PLACE/" <<<"$there" && ! recognised; then
		warn "This place already holds a second copy, made with another password."
		PASSWORD=""
		ask PASSWORD SECOND_COPY_OLD_PASSWORD "Its password (or stop here and choose an empty place)"
		PASSWORD="$(tidy_password "$PASSWORD")"
		open_copy
		recognised || die "That is not its password. Nothing was changed."
	fi
	printf '%s' "$ID_TEXT" | fed_tool rcat copy:scanova.id || die "The place cannot be written to."
	recognised || die "What was written cannot be read back."
	marker_text | fed_tool rcat "$PLACE/$MARKER" || die "The place cannot be written to."

	env_set SECOND_COPY_KIND "$KIND"
	env_set SECOND_COPY_FOLDER "$FOLDER"
	env_set SECOND_COPY_S3_ENDPOINT "$S3_URL"
	env_set SECOND_COPY_S3_REGION "$S3_PLACE_REGION"
	env_set SECOND_COPY_S3_BUCKET "$S3_PLACE_BUCKET"
	env_set SECOND_COPY_S3_ACCESS_KEY_ID "$S3_PLACE_ID"
	env_set SECOND_COPY_S3_SECRET_ACCESS_KEY "$S3_PLACE_KEY"
	env_set SECOND_COPY_PASSWORD "$PASSWORD"
	publish_status second-copy "$(jq -n --arg place "$KIND" \
		'{place: $place, finishedAt: null, files: null, bytes: null}')" ||
		warn "The admin console was not told about the second copy."
	ok "the place can be written to and read back"
	# Not into a log file: this shows the password.
	if [[ -t 1 ]]; then
		paper
	else
		info "see what to write down with: infra/scripts/second-copy.sh paper"
	fi
}

# ── run ───────────────────────────────────────────────────────────────

# The newest complete set made by backup.sh.
newest_local_set() {
	local dir
	for dir in "$BACKUP_DIR"/main/*Z/; do
		dir="$(basename "$dir")"
		[[ -s "$BACKUP_DIR/main/$dir/SHA256SUMS" && -s "$BACKUP_DIR/keys/$dir/SHA256SUMS" ]] && printf '%s\n' "$dir"
	done | sort | tail -n 1
}

# Older ones go once the new one is there, by the rule backup.sh has. Deleted files
# stay as long as the oldest set that is kept: that set may still name them.
remove_old() {
	local oldest folder name names kept
	oldest="$(date -u -d "$KEEP_DAYS days ago" +%Y%m%dT%H%M%SZ)"
	for folder in main keys; do
		names="$(list_times "$folder")"
		while IFS= read -r name; do
			[[ -z "$name" || ! "$name" < "$oldest" ]] || tool purge "copy:$folder/$name"
		done < <(head -n -"$KEEP_AT_LEAST" <<<"$names")
	done
	names="$(list_times main)"
	kept="$(head -n 1 <<<"$names")"
	names="$(list_times removed)"
	while IFS= read -r name; do
		[[ -z "$name" || -z "$kept" || ! "$name" < "$kept" ]] || tool purge "copy:removed/$name"
	done <<<"$names"
}

command_run() {
	need numfmt shuf flock
	require_set_up
	BACKUP_DIR="$(default_backup_dir)"
	[[ -d "$BACKUP_DIR" ]] || die "There is no backup yet. Run infra/scripts/backup.sh first."
	exec 7>"$BACKUP_DIR/.second-copy.lock"
	flock -n 7 || die "The second copy is already being made."
	open_place
	open_files
	mount_option "$BACKUP_DIR" /sets readonly
	require_recognised

	local set stamp in_bucket in_copy bytes keep_all=0
	set="$(newest_local_set)"
	[[ -n "$set" ]] || die "There is no complete backup in $BACKUP_DIR. Run infra/scripts/backup.sh first."
	stamp="$(date -u +%Y%m%dT%H%M%SZ)"

	# A bucket that lost most of its files in a day is an accident or an attack, and
	# the second copy is what helps then. So it is not made to look the same.
	read -r in_bucket bytes <<<"$(count_files "$FILES")"
	[[ -n "$bytes" ]] || die "The stored files cannot be listed."
	read -r in_copy _ <<<"$(count_files copy:files)"
	[[ -n "$in_copy" ]] || die "The second copy cannot be listed."
	if ((!ACCEPT_REMOVALS && in_copy >= GUARD_FILES && in_bucket * 2 < in_copy)); then
		keep_all=1
	fi

	# Files first, sets last: whatever a set in the place names is there before it.
	if ((keep_all)); then
		tool copy --size-only "$FILES" copy:files
	else
		tool sync --size-only --backup-dir "copy:removed/$stamp" "$FILES" copy:files
	fi || die "Not every stored file could be copied. The next run continues."
	tool copy --size-only --include '/main/*Z/**' --include '/keys/*Z/**' /sets copy: ||
		die "The backup could not be copied. The next run continues."

	# Read back and compared byte by byte: the newest set, and some of the files.
	tool check --download --one-way --include "/main/$set/**" --include "/keys/$set/**" /sets copy: ||
		die "The backup in the second copy differs from the one on the server."
	if ((in_bucket > 0)); then
		tool lsf -R --files-only copy:files | shuf -n "$SAMPLE_FILES" |
			fed_tool check --download --one-way --files-from - "$FILES" copy:files ||
			die "A stored file in the second copy differs from the one on the server."
	fi

	if ((keep_all)); then
		die "Only $in_bucket of $in_copy stored files are left on the server. New ones were copied, but nothing was removed from the second copy. If the files were deleted on purpose: infra/scripts/second-copy.sh run --accept-removals"
	fi
	remove_old
	[[ "$KIND" != "folder" ]] || sync -f "$FOLDER"

	jq -n --arg finishedAt "$(date -u +%Y-%m-%dT%H:%M:%SZ)" --arg set "$set" \
		--argjson files "$in_bucket" --argjson bytes "$bytes" \
		'{finishedAt: $finishedAt, set: $set, files: $files, bytes: $bytes}' >"$BACKUP_DIR/.second-copy.json"
	publish_status second-copy "$(jq --arg place "$KIND" \
		'{place: $place, finishedAt, files, bytes}' "$BACKUP_DIR/.second-copy.json")" ||
		warn "The admin console was not told about this copy."
	ok "second copy up to date: $in_bucket files ($(human "$bytes")) and the backup of $set"
}

command_status() {
	need numfmt
	require_set_up
	local last
	last="$(default_backup_dir)/.second-copy.json"
	step "Second copy"
	if [[ "$KIND" == "folder" ]]; then info "place         $FOLDER"; else info "place         $S3_URL, bucket $S3_PLACE_BUCKET"; fi
	if [[ -s "$last" ]]; then
		info "last success  $(jq -r .finishedAt "$last")"
		info "contents      $(jq -r .files "$last") files ($(human "$(jq -r .bytes "$last")")), backup of $(jq -r .set "$last")"
	else
		warn "it has not worked yet"
	fi
	open_place
	require_recognised
	ok "the place answers and the password is right; sets in it:"
	list_sets | sed 's/^/         /'
}

command_off() {
	env_set SECOND_COPY_KIND ""
	rm -f "$STATUS_DIR/second-copy.json"
	ok "no more second copies are made. What is in the place stays there, and its password stays in .env"
}

# ── After a disaster ──────────────────────────────────────────────────

choose_set() { # prints the wanted set, or the newest
	local sets
	sets="$(list_sets)"
	[[ -n "$sets" ]] || die "There is no complete set in the second copy."
	if [[ -z "$TIME" || "$TIME" == "latest" ]]; then
		tail -n 1 <<<"$sets"
	else
		grep -x -- "$TIME" <<<"$sets" || die "There is no set $TIME. See them with: fetch --list"
	fi
}

command_fetch() {
	need sha256sum
	load_settings
	[[ "$KIND" != "s3" || (-n "$S3_URL" && -n "$S3_PLACE_KEY") ]] || ask_s3
	[[ -n "$KIND" ]] || die "Say where the copy is: fetch --to DIR folder PLACE, or fetch --to DIR s3."
	[[ -n "$PASSWORD" ]] || ask PASSWORD SECOND_COPY_PASSWORD "Password of the second copy"
	PASSWORD="$(tidy_password "$PASSWORD")"
	open_place
	require_recognised
	if ((LIST)); then
		list_sets
		return 0
	fi
	[[ -n "$TO" ]] || die "Say where to put the sets: --to DIR."
	mkdir -p "$TO"
	TO="$(readlink -f "$TO")"
	local set half
	set="$(choose_set)"
	mount_option "$TO" /out
	for half in main keys; do
		tool copy "copy:$half/$set" "/out/$half/$set" || die "The set could not be fetched."
		(cd "$TO/$half/$set" && sha256sum --quiet --strict -c SHA256SUMS) || die "The $half half of $set is damaged. Try an earlier one."
	done
	ok "the backup of $set is in $TO"
	cat <<TEXT

   Next:
     infra/scripts/restore.sh --dir '$TO' $set
     infra/scripts/second-copy.sh fetch-files --time $set
TEXT
}

command_fetch_files() {
	need numfmt
	require_set_up
	open_place
	open_files
	require_recognised
	local set removed names count bytes
	set="$(choose_set)"
	names="$(list_times removed)"
	tool copy --size-only copy:files "$FILES" || die "Not every file could be brought back. Run it again: it continues."
	# Files that were deleted after that backup: its database still knows them.
	while IFS= read -r removed; do
		[[ -z "$removed" || ! "$removed" > "$set" ]] ||
			tool copy --size-only "copy:removed/$removed" "$FILES" || die "Not every file could be brought back. Run it again: it continues."
	done <<<"$names"
	tool check --size-only --one-way copy:files "$FILES" 2> >(grep -v 'No common hash' >&2) || die "Some files are missing in the bucket. Run it again: it continues."
	read -r count bytes <<<"$(count_files "$FILES")"
	ok "the stored files are back: $count files ($(human "$bytes"))"
}

# ── Main ──────────────────────────────────────────────────────────────

ACTION="${1:-}"
[[ $# -eq 0 ]] || shift
ANYWAY=0 ACCEPT_REMOVALS=0 LIST=0 TO="" TIME="" FILES="" BACKUP_DIR=""
while [[ $# -gt 0 ]]; do
	case "$1" in
	folder)
		KIND="folder"
		FOLDER="${2:?folder needs a path}"
		shift
		;;
	s3) KIND="s3" ;;
	--anyway) ANYWAY=1 ;;
	--accept-removals) ACCEPT_REMOVALS=1 ;;
	--list) LIST=1 ;;
	--to)
		TO="${2:?--to needs a folder}"
		shift
		;;
	--time)
		TIME="${2:?--time needs a value}"
		shift
		;;
	*)
		usage >&2
		die "Unknown option: $1"
		;;
	esac
	shift
done

case "$ACTION" in
-h | --help | "")
	usage
	exit 0
	;;
off)
	command_off
	exit 0
	;;
paper)
	require_set_up
	paper
	exit 0
	;;
esac
need_docker
need jq
case "$ACTION" in
set-up) command_set_up ;;
run) command_run ;;
status) command_status ;;
fetch) command_fetch ;;
fetch-files) command_fetch_files ;;
*)
	usage >&2
	die "Unknown command: $ACTION"
	;;
esac
