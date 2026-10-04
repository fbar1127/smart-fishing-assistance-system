-- IsdaYou web admin portal: security rules (Step 8a).
-- Run AFTER schema.sql: Dashboard → SQL Editor → New query → paste → Run. Safe to run more than once.
--
-- Who can do what after this script:
--   anon (the phone app key)      read species/zones/advisories, insert-only logs   (unchanged, see schema.sql)
--   signed-in user, not an admin  can only read their own admins row (= none), nothing else
--   signed-in admin               read + insert/update/delete species, zones, advisories;
--                                 read identifications and catch_logs (for the dashboard)
-- Admins are added only by hand in the SQL Editor (there is no insert policy on admins).

-- 1. Admin list (one row per Supabase Auth user who may use the portal)
create table if not exists admins (
  user_id    uuid primary key references auth.users(id) on delete cascade,
  email      text,
  role       text not null default 'admin',
  created_at timestamptz not null default now()
);
alter table admins enable row level security;
grant select on admins to authenticated;
drop policy if exists admins_read_own on admins;
create policy admins_read_own on admins for select to authenticated using (user_id = auth.uid());

-- 2. is_admin(): true when the signed-in user has a row in admins.
--    security definer = runs as the table owner, so it can look at admins without being blocked by RLS.
create or replace function public.is_admin() returns boolean
  language sql stable security definer set search_path = public
as $$
  select exists (select 1 from public.admins where user_id = auth.uid());
$$;
revoke all on function public.is_admin() from public;
grant execute on function public.is_admin() to anon, authenticated;

-- 3. Who last changed a row. Default fills it on insert; the trigger below fills it on update.
--    (null = changed in the Supabase dashboard or SQL Editor, not through the portal)
alter table species    add column if not exists updated_by uuid default auth.uid();
alter table zones      add column if not exists updated_by uuid default auth.uid();
alter table advisories add column if not exists updated_by uuid default auth.uid();

create or replace function set_updated_by() returns trigger language plpgsql as $$
begin new.updated_by = auth.uid(); return new; end $$;
drop trigger if exists t_species_by on species;       create trigger t_species_by    before update on species    for each row execute function set_updated_by();
drop trigger if exists t_zones_by on zones;           create trigger t_zones_by      before update on zones      for each row execute function set_updated_by();
drop trigger if exists t_advisories_by on advisories; create trigger t_advisories_by before update on advisories for each row execute function set_updated_by();

-- updated_at on every update (same triggers as schema.sql, re-created here in case they are missing).
-- The phone downloads only rows whose updated_at is newer than its last sync, so this must never be skipped.
create or replace function touch_updated_at() returns trigger language plpgsql as $$
begin new.updated_at = now(); return new; end $$;
drop trigger if exists t_species on species;       create trigger t_species    before update on species    for each row execute function touch_updated_at();
drop trigger if exists t_zones on zones;           create trigger t_zones      before update on zones      for each row execute function touch_updated_at();
drop trigger if exists t_advisories on advisories; create trigger t_advisories before update on advisories for each row execute function touch_updated_at();

-- 4. Admin policies. The anon policies from schema.sql (read_species, read_zones, read_advisories,
--    add_ident, add_catch) are NOT touched. A signed-in user has the role "authenticated", not "anon",
--    so admins also need their own select policies (an update must be able to see the row first).
grant select, insert, update, delete on species, zones, advisories to authenticated;
grant select on identifications, catch_logs, zones_geojson to authenticated;

drop policy if exists admin_select_species on species;  create policy admin_select_species on species for select to authenticated using (is_admin());
drop policy if exists admin_insert_species on species;  create policy admin_insert_species on species for insert to authenticated with check (is_admin());
drop policy if exists admin_update_species on species;  create policy admin_update_species on species for update to authenticated using (is_admin()) with check (is_admin());
drop policy if exists admin_delete_species on species;  create policy admin_delete_species on species for delete to authenticated using (is_admin());

drop policy if exists admin_select_zones on zones;  create policy admin_select_zones on zones for select to authenticated using (is_admin());
drop policy if exists admin_insert_zones on zones;  create policy admin_insert_zones on zones for insert to authenticated with check (is_admin());
drop policy if exists admin_update_zones on zones;  create policy admin_update_zones on zones for update to authenticated using (is_admin()) with check (is_admin());
drop policy if exists admin_delete_zones on zones;  create policy admin_delete_zones on zones for delete to authenticated using (is_admin());

drop policy if exists admin_select_advisories on advisories;  create policy admin_select_advisories on advisories for select to authenticated using (is_admin());
drop policy if exists admin_insert_advisories on advisories;  create policy admin_insert_advisories on advisories for insert to authenticated with check (is_admin());
drop policy if exists admin_update_advisories on advisories;  create policy admin_update_advisories on advisories for update to authenticated using (is_admin()) with check (is_admin());
drop policy if exists admin_delete_advisories on advisories;  create policy admin_delete_advisories on advisories for delete to authenticated using (is_admin());

-- 5. Uploaded logs: admins may read them (dashboard, Step 8c). Nobody may edit them through the API.
drop policy if exists admin_select_ident on identifications; create policy admin_select_ident on identifications for select to authenticated using (is_admin());
drop policy if exists admin_select_catch on catch_logs;      create policy admin_select_catch on catch_logs      for select to authenticated using (is_admin());

-- Note: the phone sync only downloads changed rows, it never sees deletions.
-- To retire a zone or advisory, set is_active = false instead of deleting it.
