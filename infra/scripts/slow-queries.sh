#!/usr/bin/env bash
# Scanova — which database queries take the most time.
#
# PostgreSQL counts every query of the two databases (extension
# pg_stat_statements, infra/postgres/postgresql.conf): how often it ran and how
# long it took. It keeps the text of a query with $1, $2 … in place of the
# values, so nothing of a document, an account or a key is in it.
#
# Reads only, unless --reset is given.

set -Eeuo pipefail

# shellcheck source=infra/scripts/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

LIMIT=15
SORT="slowest"
RESET=0

usage() {
	cat <<'USAGE'
Usage: infra/scripts/slow-queries.sh [--by slowest|total|calls] [--limit N] [--reset]

  --by slowest   The highest average time first (the default).
  --by total     What the database spent the most time on altogether.
  --by calls     What ran most often.
  --limit N      How many to show. Default: 15.
  --reset        Forget the counts and start again, for example after a change.
USAGE
}

while [[ $# -gt 0 ]]; do
	case "$1" in
	--by)
		SORT="${2:?--by needs a value}"
		shift
		;;
	--limit)
		LIMIT="${2:?--limit needs a value}"
		shift
		;;
	--reset) RESET=1 ;;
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
[[ "$LIMIT" =~ ^[1-9][0-9]{0,3}$ ]] || die "--limit must be a number from 1 to 9999."
case "$SORT" in
slowest) order="mean_exec_time" ;;
total) order="total_exec_time" ;;
calls) order="calls" ;;
*) die "--by must be slowest, total or calls." ;;
esac

need_docker
[[ -f "$ENV_FILE" ]] || die "$ENV_FILE does not exist. Run infra/scripts/bootstrap.sh first."
resolve_mode ""
service_running postgres || die "The database is not running."

# The counts live in the maintenance database, where only the superuser may look.
sql() { pg_super -d postgres "$@"; }
loaded="$(sql -At -c "SELECT count(*) FROM pg_extension WHERE extname = 'pg_stat_statements' AND current_setting('shared_preload_libraries') LIKE '%pg_stat_statements%'")"
[[ "$loaded" == "1" ]] || die "The database does not count its queries yet. Run infra/scripts/bootstrap.sh (every deploy does); on a development machine also: infra/scripts/compose.sh restart postgres"

if ((RESET)); then
	sql -At -c "SELECT pg_stat_statements_reset()" >/dev/null
	ok "the counts start again from zero"
	exit 0
fi

databases="'$(env_require POSTGRES_DB)'"
[[ "$(keys_db_location)" != "bundled" ]] || databases+=", '$(env_require KEYS_POSTGRES_DB)'"

sql -At -c "SELECT 'Counted since ' || to_char(stats_reset AT TIME ZONE 'UTC', 'YYYY-MM-DD HH24:MI') || ' UTC. Times in milliseconds.' FROM pg_stat_statements_info"
sql -P pager=off -P border=1 -c "
	SELECT d.datname AS database,
		s.calls,
		round(s.mean_exec_time::numeric, 1) AS average,
		round(s.max_exec_time::numeric, 1) AS longest,
		round(s.total_exec_time::numeric) AS total,
		s.rows,
		left(regexp_replace(s.query, '\s+', ' ', 'g'), 160) AS query
	FROM pg_stat_statements s
	JOIN pg_database d ON d.oid = s.dbid
	WHERE d.datname IN ($databases)
	ORDER BY s.$order DESC
	LIMIT $LIMIT"
