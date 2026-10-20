-- Conservation status per species, set by admins in the web portal and shown to fishers in the app.
-- Run after schema.sql and admin_portal.sql. Safe to run more than once.
-- Supabase: Dashboard → SQL Editor → New query → paste → Run.
--
-- Statuses are never invented: every species starts as 'not_set'. An admin sets a status only with a source
-- (e.g. IUCN Red List page or a BFAR Fisheries Administrative Order, with link).

-- 1. New columns. Only ADDED (never renamed or removed): the phone sync reads species with select=* and
--    ignores columns it does not know, so older app versions keep working.
alter table species add column if not exists conservation_status text not null default 'not_set';
alter table species add column if not exists conservation_note   text default '';
alter table species add column if not exists conservation_source text default '';

alter table species drop constraint if exists species_conservation_status_check;
alter table species add constraint species_conservation_status_check
  check (conservation_status in ('not_set','vulnerable','endangered','critically_endangered'));

-- 2. A status other than not_set needs a source. Added "not valid" first, then validated:
--    every row starts as not_set, so the validation passes.
alter table species drop constraint if exists species_conservation_source_check;
alter table species add constraint species_conservation_source_check
  check (conservation_status = 'not_set' or coalesce(trim(conservation_source), '') <> '') not valid;
alter table species validate constraint species_conservation_source_check;

-- 3. The phone downloads only species rows whose updated_at changed since its last sync, so a status change must
--    move updated_at. These are the same triggers as schema.sql / admin_portal.sql, re-created here in case
--    they are missing. The phone reads the species table directly (no view or function to update).
create or replace function touch_updated_at() returns trigger language plpgsql as $$
begin new.updated_at = now(); return new; end $$;
drop trigger if exists t_species on species;
create trigger t_species before update on species for each row execute function touch_updated_at();

alter table species add column if not exists updated_by uuid default auth.uid();
create or replace function set_updated_by() returns trigger language plpgsql as $$
begin new.updated_by = auth.uid(); return new; end $$;
drop trigger if exists t_species_by on species;
create trigger t_species_by before update on species for each row execute function set_updated_by();

-- Tell the REST API about the new columns right away (otherwise it can take a minute).
notify pgrst, 'reload schema';
