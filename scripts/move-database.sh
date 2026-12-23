#!/usr/bin/env bash
# Copies RepCheck's tables from OLD_DB_URL to NEW_DB_URL (Supabase's "Session pooler" addresses).
#   check   says where both databases are and whether the new one is empty or still the same. Changes nothing.
#   copy    copies everything, then compares every table. Only ever reads the old database, and refuses a new
#           one that already has tables. Stop the server first, so nobody saves a workout halfway.
# The log is public, so it never shows what is in a row, nor how many there are.
set -euo pipefail
mode=${1:?check or copy}
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

fail() { echo "::error::$1"; exit 1; }

# Splits an address by hand, so a password with @ : / # in it works without encoding.
use() {
  local url; url=$(tr -d '[:space:]' <<< "${!1:-}") # a pasted line break would end up in the database's name
  [[ $url =~ ^postgres(ql)?:// ]] || fail "$1 should start with postgresql://"
  local rest=${url#*://}
  local login=${rest%@*} place=${rest##*@}
  export PGUSER=${login%%:*} PGPASSWORD=${login#*:} PGSSLMODE=${DB_SSLMODE:-require} PGCONNECT_TIMEOUT=20 PGTZ=UTC
  local hostport=${place%%/*} name=${place#*/}
  export PGHOST=${hostport%%:*} PGPORT=5432 PGDATABASE=${name%%\?*}
  [[ $hostport == *:* ]] && PGPORT=${hostport##*:}
  # Supabase writes [YOUR-PASSWORD] in some places and [YOUR-DATABASE-PASSWORD] in others.
  [[ $PGPASSWORD != *"[YOUR-"* ]] || fail "$1 still has the [YOUR-...] placeholder: put the real password there"
  # The placeholder's brackets are easily left around the real password.
  if [[ $PGPASSWORD == "["*"]" ]]; then PGPASSWORD=${PGPASSWORD:1:-1}; fi
  if [[ -n ${GITHUB_ACTIONS:-} && -n $PGPASSWORD ]]; then echo "::add-mask::$PGPASSWORD"; fi
  [[ $PGHOST != db.*.supabase.co ]] || fail "$1 is the direct address, which GitHub can't reach: use Session pooler"
}
ask() { psql -XqAt -v ON_ERROR_STOP=1 -v VERBOSITY=terse -c "$1"; }
tables() { ask "select tablename from pg_tables where schemaname = 'public' order by 1"; }
where() {
  local region=$PGHOST
  [[ $PGHOST =~ ^aws-[0-9]+-(.+)\.pooler\. ]] && region=${BASH_REMATCH[1]}
  echo "$1: $region, Postgres $(ask 'show server_version'), $(tables | wc -l) tables"
}
# One line a table: name, rows, and a fingerprint of all its contents whatever order they come in.
fingerprint() {
  local t
  for t in $(tables); do
    ask "begin read only; select '$t', count(*), coalesce(md5(string_agg(h, '' order by h)), '-')
         from (select md5(r::text) h from public.\"$t\" r) x; commit"
  done
}

open() { use "$1"; ask 'select 1' > /dev/null 2>&1 || fail "Can't open the database in $1: check the address and password"; }

open OLD_DB_URL
where "Old database"
open NEW_DB_URL
where "New database"
[[ $OLD_DB_URL != "$NEW_DB_URL" ]] || fail "Both addresses are the same database"
if [[ $mode == check && $(tables | wc -l) -gt 0 ]]; then
  fingerprint > "$work/new"
  use OLD_DB_URL
  fingerprint > "$work/old"
  if cmp -s "$work/old" "$work/new"; then echo "Already copied. Both databases are the same."; exit 0; fi
  echo "Already copied, but these tables differ now: $(comm -3 <(sort "$work/old") <(sort "$work/new") | tr -d '\t' | cut -d'|' -f1 | sort -u | tr '\n' ' ')"
  exit 0
fi
[[ $(tables | wc -l) -eq 0 ]] || fail "The new database already has tables, so nothing was copied"
if [[ $mode == check ]]; then echo "Ready to copy."; exit 0; fi

use OLD_DB_URL
fingerprint > "$work/before"
grep -q '^users|' "$work/before" || fail "The old database has no users table: is it the right one?"
pg_dump --table='public.*' --no-owner --no-privileges > "$work/dump.sql" 2> "$work/log" || fail "Reading the old database failed"

use NEW_DB_URL
# All or nothing: a problem halfway leaves the new database empty.
psql -Xq -1 -v ON_ERROR_STOP=1 -v VERBOSITY=terse -f "$work/dump.sql" > /dev/null 2> "$work/log" \
  || { grep -m3 -o 'ERROR:.*' "$work/log" || true; fail "Writing the new database failed, so it was left empty"; }
fingerprint > "$work/new"
use OLD_DB_URL
fingerprint > "$work/after"

cmp -s "$work/before" "$work/after" || fail "Someone saved something during the copy. Stop the server and copy into a fresh project"
cmp -s "$work/new" "$work/after" || fail "The copy differs from the old database: keep using the old one"
echo "Copied $(wc -l < "$work/new") tables. Every row in both databases is the same."
