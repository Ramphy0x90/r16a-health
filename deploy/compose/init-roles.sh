#!/bin/sh
# Creates the owner and runtime roles on first database start. Passwords arrive as psql
# variables and are quoted by psql itself, so they cannot break out of the statement.
set -eu

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
  -v owner_pw="$PULSE_OWNER_PASSWORD" -v app_pw="$PULSE_APP_PASSWORD" <<'SQL'
create role r16a_pulse_owner login password :'owner_pw' nosuperuser nocreatedb nocreaterole;
create role r16a_pulse_app login password :'app_pw' nosuperuser nocreatedb nocreaterole;
create database pulse owner r16a_pulse_owner;
revoke all on database pulse from public;
grant connect on database pulse to r16a_pulse_app;
SQL

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname pulse <<'SQL'
alter schema public owner to r16a_pulse_owner;
revoke create on schema public from public;
grant usage on schema public to r16a_pulse_app;
alter default privileges for role r16a_pulse_owner in schema public
  grant select, insert, update, delete on tables to r16a_pulse_app;
alter default privileges for role r16a_pulse_owner in schema public
  grant usage, select on sequences to r16a_pulse_app;
SQL
