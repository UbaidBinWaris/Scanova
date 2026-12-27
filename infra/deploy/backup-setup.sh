#!/usr/bin/env bash
# Scanova — nightly backup on the server. One-time root step, safe to re-run:
#
#   sudo bash /opt/scanova/current/infra/deploy/backup-setup.sh            set up
#   sudo bash /opt/scanova/current/infra/deploy/backup-setup.sh --remove   undo
#
# And, once there is a place for it, the second copy: everything encrypted on
# another disk or in online storage, every night after the backup.
#
#   … backup-setup.sh --second-copy /mnt/usb/scanova   a folder on another disk
#   … backup-setup.sh --second-copy s3                 S3-compatible storage; asks
#                                                      for address, bucket and key
#   … backup-setup.sh --no-second-copy                 stop making it
#
# What it does, and nothing else:
#   1. scanova-backup.service: runs the live release's infra/scripts/backup.sh as
#      the user `scanova`, which may write to /opt/scanova/shared only
#   2. scanova-backup.timer: starts it every night at 03:30 server time, or at
#      the next start if the server was off
#   3. makes the first backup right away and says whether it worked
#   4. with a second copy: scanova-second-copy.service, started when the backup
#      has worked, and the first copy right away
# Backups stay in /opt/scanova/shared/backups for 7 days, and as long in the
# second copy.
set -euo pipefail

BASE=/opt/scanova
APP_USER=scanova
UNITS=/etc/systemd/system
NAME=scanova-backup
COPY_NAME=scanova-second-copy
COPY_SCRIPT="$BASE/current/infra/scripts/second-copy.sh"

say() { printf '\n== %s\n' "$*"; }
ok() { printf '   ok  %s\n' "$*"; }
die() {
	printf '   error  %s\n' "$*" >&2
	exit 1
}

[[ "$(id -u)" -eq 0 ]] || die "run it with sudo."

PLACE=""
case "${1:-}" in
"") ;;
--remove)
	systemctl disable --now "$NAME.timer" >/dev/null 2>&1 || true
	rm -f "$UNITS/$NAME.timer" "$UNITS/$NAME.service" "$UNITS/$COPY_NAME.service"
	systemctl daemon-reload
	ok "the nightly backup is removed; the backups in $BASE/shared/backups are still there"
	exit 0
	;;
--second-copy)
	PLACE="${2:-}"
	[[ "$PLACE" == "s3" || "$PLACE" == /* ]] || die "say where: --second-copy /full/path/of/a/folder, or --second-copy s3"
	[[ "$PLACE" != /home/* && "$PLACE" != /root/* ]] || die "the nightly job cannot see /home and /root. Choose a folder under /mnt or /srv."
	;;
--no-second-copy) ;;
*) die "unknown option $1 (--second-copy, --no-second-copy or --remove)" ;;
esac

id "$APP_USER" >/dev/null 2>&1 || die "there is no user $APP_USER: run server-setup.sh first."
[[ -x "$BASE/current/infra/scripts/backup.sh" ]] || die "the live release cannot make backups yet: deploy the newest version first."
[[ $# -eq 0 || -x "$COPY_SCRIPT" ]] || die "the live release cannot make a second copy yet: deploy the newest version first."

as_app() { (cd "$BASE/current" && runuser -u "$APP_USER" -- env HOME="$BASE" "$@"); }

case "${1:-}" in
--second-copy)
	if [[ "$PLACE" == "s3" ]]; then
		as_app "$COPY_SCRIPT" set-up s3
	else
		# Only the folder itself: what else is on the disk stays as it is.
		[[ -d "$(dirname "$PLACE")" ]] || die "$(dirname "$PLACE") does not exist: connect the disk first."
		[[ -d "$PLACE" ]] || install -d -o "$APP_USER" -g "$APP_USER" -m 700 "$PLACE"
		as_app "$COPY_SCRIPT" set-up folder "$PLACE"
	fi
	;;
--no-second-copy) as_app "$COPY_SCRIPT" off ;;
esac

# Whether there is one is written in .env, so running this again changes nothing.
second_copy_on() { [[ -x "$COPY_SCRIPT" ]] && grep -qE '^SECOND_COPY_KIND=(folder|s3)$' "$BASE/shared/.env"; }

# What both jobs may do: run as $APP_USER, write to $BASE/shared, talk to Docker.
sandbox() {
	cat <<UNIT
Nice=10
IOSchedulingClass=idle
UMask=0077
NoNewPrivileges=yes
ProtectSystem=strict
ReadWritePaths=$BASE/shared
ProtectHome=yes
PrivateTmp=yes
PrivateDevices=yes
ProtectKernelTunables=yes
ProtectKernelModules=yes
ProtectControlGroups=yes
RestrictSUIDSGID=yes
RestrictAddressFamilies=AF_UNIX
UNIT
}

say "Nightly timer"
cat >"$UNITS/$NAME.service" <<UNIT
# Written by Scanova's infra/deploy/backup-setup.sh.
[Unit]
Description=Scanova backup (databases, vault, keys)
Wants=docker.service
After=docker.service
$(if second_copy_on; then echo "OnSuccess=$COPY_NAME.service"; fi)

[Service]
Type=oneshot
User=$APP_USER
ExecStart=$BASE/current/infra/scripts/backup.sh
TimeoutStartSec=30min
$(sandbox)
UNIT
if second_copy_on; then
	cat >"$UNITS/$COPY_NAME.service" <<UNIT
# Written by Scanova's infra/deploy/backup-setup.sh.
[Unit]
Description=Scanova second copy (backups and stored files, encrypted, elsewhere)
Wants=docker.service
After=docker.service

[Service]
Type=oneshot
User=$APP_USER
ExecStart=$COPY_SCRIPT run
# The first copy of everything may take the whole night and day.
TimeoutStartSec=20h
$(sandbox)
UNIT
else
	rm -f "$UNITS/$COPY_NAME.service"
fi
cat >"$UNITS/$NAME.timer" <<UNIT
# Written by Scanova's infra/deploy/backup-setup.sh.
[Unit]
Description=Scanova backup every night

[Timer]
OnCalendar=*-*-* 03:30:00
RandomizedDelaySec=10min
# A night the server was off is made up for at the next start.
Persistent=true

[Install]
WantedBy=timers.target
UNIT
systemctl daemon-reload
systemctl enable --now "$NAME.timer" >/dev/null 2>&1
ok "next run: $(systemctl show "$NAME.timer" -p NextElapseUSecRealtime --value)"

# last_run SERVICE — what its last run printed, without the runs before it.
last_run() {
	local run
	run="$(systemctl show "$1.service" -p InvocationID --value)"
	journalctl "_SYSTEMD_INVOCATION_ID=$run" + "INVOCATION_ID=$run" -n 20 --no-pager -o cat || true
}

say "First backup"
if ! systemctl start "$NAME.service" 2>/dev/null; then
	last_run "$NAME" >&2
	die "the first backup failed; the lines above say why."
fi
newest="$(find "$BASE/shared/backups/main" -mindepth 1 -maxdepth 1 -type d -name '*Z' | sort | tail -n 1)"
[[ -n "$newest" && -s "$newest/main.dump" && -s "$newest/vault.snap" ]] || die "the backup is not complete."
ok "the databases, the vault and the keys are backed up"

if second_copy_on; then
	say "First second copy"
	echo "   This copies every stored file once and can take long. It goes on when you"
	echo "   close this window; see how it went with: systemctl status $COPY_NAME.service"
	# The backup above has started it already (OnSuccess); this waits for the same run.
	if ! systemctl start "$COPY_NAME.service" 2>/dev/null; then
		last_run "$COPY_NAME" >&2
		die "the second copy failed; the lines above say why."
	fi
	last_run "$COPY_NAME"
fi

say "Done"
echo "   Check it:   systemctl status $NAME.service"
echo "   Backups:    sudo ls $BASE/shared/backups/main"
if second_copy_on; then
	echo "   2nd copy:   sudo -u $APP_USER -H $COPY_SCRIPT status"
	echo "   Paper:      sudo -u $APP_USER -H $COPY_SCRIPT paper"
else
	echo "   2nd copy:   none. Everything is on this one disk. See infra/README.md, chapter 4"
fi
echo "   Restore:    infra/README.md, chapter 4"
