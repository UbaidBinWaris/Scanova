#!/usr/bin/env bash
# Scanova — nightly backup on the server. One-time root step, safe to re-run:
#
#   sudo bash /opt/scanova/current/infra/deploy/backup-setup.sh            set up
#   sudo bash /opt/scanova/current/infra/deploy/backup-setup.sh --remove   undo
#
# What it does, and nothing else:
#   1. scanova-backup.service: runs the live release's infra/scripts/backup.sh as
#      the user `scanova`, which may write to /opt/scanova/shared only
#   2. scanova-backup.timer: starts it every night at 03:30 server time, or at
#      the next start if the server was off
#   3. makes the first backup right away and says whether it worked
# Backups stay in /opt/scanova/shared/backups for 7 days.
set -euo pipefail

BASE=/opt/scanova
APP_USER=scanova
UNITS=/etc/systemd/system
NAME=scanova-backup

say() { printf '\n== %s\n' "$*"; }
ok() { printf '   ok  %s\n' "$*"; }
die() {
	printf '   error  %s\n' "$*" >&2
	exit 1
}

[[ "$(id -u)" -eq 0 ]] || die "run it with sudo."

case "${1:-}" in
"") ;;
--remove)
	systemctl disable --now "$NAME.timer" >/dev/null 2>&1 || true
	rm -f "$UNITS/$NAME.timer" "$UNITS/$NAME.service"
	systemctl daemon-reload
	ok "the nightly backup is removed; the backups in $BASE/shared/backups are still there"
	exit 0
	;;
*) die "unknown option $1 (only --remove)" ;;
esac

id "$APP_USER" >/dev/null 2>&1 || die "there is no user $APP_USER: run server-setup.sh first."
[[ -x "$BASE/current/infra/scripts/backup.sh" ]] || die "the live release cannot make backups yet: deploy the newest version first."

say "1/2  Nightly timer"
cat >"$UNITS/$NAME.service" <<UNIT
# Written by Scanova's infra/deploy/backup-setup.sh.
[Unit]
Description=Scanova backup (databases, vault, keys)
Wants=docker.service
After=docker.service

[Service]
Type=oneshot
User=$APP_USER
ExecStart=$BASE/current/infra/scripts/backup.sh
TimeoutStartSec=30min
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

# What the last run printed, without the runs before it.
last_run() {
	local run
	run="$(systemctl show "$NAME.service" -p InvocationID --value)"
	journalctl "_SYSTEMD_INVOCATION_ID=$run" + "INVOCATION_ID=$run" -n 20 --no-pager -o cat || true
}

say "2/2  First backup"
if ! systemctl start "$NAME.service" 2>/dev/null; then
	last_run >&2
	die "the first backup failed; the lines above say why."
fi
newest="$(find "$BASE/shared/backups/main" -mindepth 1 -maxdepth 1 -type d -name '*Z' | sort | tail -n 1)"
[[ -n "$newest" && -s "$newest/main.dump" && -s "$newest/vault.snap" ]] || die "the backup is not complete."
ok "the databases, the vault and the keys are backed up"

say "Done"
echo "   Check it:   systemctl status $NAME.service"
echo "   Backups:    sudo ls $BASE/shared/backups/main"
echo "   Restore:    infra/README.md, chapter 4"
