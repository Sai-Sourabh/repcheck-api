#!/usr/bin/env bash
# Fills OLD_DB_URL (a throwaway) with RepCheck's real tables and made-up rows, copies it, and tries what can go wrong.
set -euo pipefail
cd "$(dirname "$0")/.."
move=scripts/move-database.sh
sql() { # sql OLD_DB_URL|NEW_DB_URL, then psql's own arguments
  local url=${!1}; shift
  local place=${url##*@}; local hostport=${place%%/*}
  PGPASSWORD='p@ss:w/#rd' PGUSER=postgres PGHOST=${hostport%%:*} PGPORT=${hostport##*:} PGDATABASE=${place#*/} \
    PGSSLMODE=disable psql -XqAt -v ON_ERROR_STOP=1 "$@"
}
expect_fail() { # what it should say, then the command
  local says=$1 out; shift
  if out=$("$@" 2>&1); then echo "should have failed: $says"; exit 1; fi
  [[ $out == *"$says"* ]] || { echo "expected: $says"; echo "got: $out"; exit 1; }
  echo "ok, stops: $says"
}

for f in $(ls src/main/resources/db/migration/V*.sql | sort -V); do sql OLD_DB_URL -f "$f"; done
sql OLD_DB_URL <<'SQL'
create table flyway_schema_history(installed_rank int primary key, version text, checksum int);
insert into flyway_schema_history values (1, '1', -123);
insert into users(email, password_hash, display_name, body_weight_kg)
  select 'u'||i||'@example.test', 'h'||i, E'Tab\t'||i||E' ''ü\n\\N', 70+i/3.0 from generate_series(1, 8) i;
insert into workout_sessions(user_id, name, session_date, notes, total_volume_kg)
  select id, 'Push', date '2026-12-01'+(g%20), E'it''s; a\\note', g*1.1 from users, generate_series(1, 40) g;
insert into session_sets(session_id, exercise_id, set_number, seq, weight_kg, reps, estimated_1rm)
  select s.id, (select id from exercises order by name limit 1), n, n, 22.5+n/7.0, 8, 30.1
  from workout_sessions s, generate_series(1, 5) n;
SQL
[[ $(sql OLD_DB_URL -c 'select count(*) from session_sets') == 1600 ]] || { echo "practice data missing"; exit 1; }

OLD_DB_URL=${OLD_DB_URL/p@ss/nope} expect_fail "Can't open the database in OLD_DB_URL" bash $move check
NEW_DB_URL='postgresql://postgres.x:[YOUR-PASSWORD]@aws-1-ap-southeast-1.pooler.supabase.com:5432/postgres' \
  expect_fail 'placeholder' bash $move check
NEW_DB_URL='postgresql://postgres.x:[YOUR-DATABASE-PASSWORD]@aws-1-ap-southeast-1.pooler.supabase.com:5432/postgres' \
  expect_fail 'placeholder' bash $move check
NEW_DB_URL='postgresql://postgres:x@db.abc.supabase.co:5432/postgres' expect_fail 'use Session pooler' bash $move check
NEW_DB_URL=$OLD_DB_URL expect_fail 'same database' bash $move check

OLD_DB_URL=${OLD_DB_URL/p@ss:w\/#rd/[p@ss:w\/#rd]} bash $move check
bash $move check
[[ $(sql NEW_DB_URL -c "select count(*) from pg_tables where schemaname='public'") == 0 ]] || { echo "check wrote something"; exit 1; }
bash $move copy
for t in users workout_sessions session_sets exercises; do
  [[ $(sql OLD_DB_URL -c "select count(*) from $t") == $(sql NEW_DB_URL -c "select count(*) from $t") ]] || { echo "$t differs"; exit 1; }
done
rules="select string_agg(conrelid::regclass::text||conname||contype::text, ',' order by conrelid::regclass::text, conname) from pg_constraint
  where connamespace='public'::regnamespace and contype <> 'n'"
same() { # what, query: an empty answer counts as a failure
  local a b; a=$(sql OLD_DB_URL -c "$2"); b=$(sql NEW_DB_URL -c "$2")
  [[ -n $a && $a == "$b" ]] || { echo "$1 differ"; exit 1; }
}
same "keys and rules" "$rules"
indexes="select string_agg(indexdef, ';' order by indexname) from pg_indexes where schemaname='public'"
same "indexes" "$indexes"
expect_fail 'already has tables' bash $move copy
[[ $(bash $move check) == *"Both databases are the same"* ]] || { echo "check should say they are the same"; exit 1; }
sql OLD_DB_URL -c "update users set display_name = 'changed' where email = 'u1@example.test'"
[[ $(bash $move check) == *"differ now: users "* ]] || { echo "check should name the changed table"; exit 1; }
echo "All good."
