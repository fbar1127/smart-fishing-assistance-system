-- IsdaYou web admin portal: security rules (Step 8a).
-- Run AFTER schema.sql: Dashboard → SQL Editor → New query → paste → Run. Safe to run more than once.
--
-- Who can do what after this script:
--   anon (the phone app key)      read species/zones/advisories; logs only through upload_logs.sql functions
--   signed-in user, not an admin  can only read their own admins row (= none), nothing else
--   signed-in admin               read + insert/update/delete species, zones, advisories;
--                                 NO direct reading of identifications / catch_logs (Step 8e: only counts,
--                                 through admin_dashboard() in dashboard.sql)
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
grant select on zones_geojson to authenticated;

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

-- 5. Uploaded logs: no direct access through the API for signed-in users, admins included (Step 8e).
--    Rows hold the install id and the exact location, so the browser must never get them. The Dashboard reads
--    counts only, from admin_dashboard() in dashboard.sql. Admins can still see rows in the Supabase dashboard.
drop policy if exists admin_select_ident on identifications;
drop policy if exists admin_select_catch on catch_logs;
revoke all on identifications, catch_logs from authenticated;

-- Note: the phone sync only downloads changed rows, it never sees deletions.
-- To retire a zone or advisory, set is_active = false instead of deleting it.

-- ============================================================================================
-- Step 8b: zones map editor
-- ============================================================================================

-- 6. Admins may see each other's emails (to show "last changed by" on every zone).
--    A non-admin still sees only their own row (admins_read_own above).
drop policy if exists admins_read_all on admins;
create policy admins_read_all on admins for select to authenticated using (is_admin());

-- 7. What the portal's Zones page reads: every zone with its boundary as GeoJSON and who changed it last.
--    security_invoker = the reader's own RLS applies, so only admins see rows. The phone app keeps using
--    zones_geojson (schema.sql), which is not changed here.
create or replace view admin_zones with (security_invoker = true) as
  select z.id, z.name, z.zone_type, z.authority, z.rule_text, z.active_from, z.active_to, z.source_url,
         z.is_active, z.updated_at, z.updated_by, a.email as updated_by_email,
         st_asgeojson(z.boundary)::json as geometry
  from zones z
  left join admins a on a.user_id = z.updated_by;
revoke all on admin_zones from anon, public;   -- Supabase grants new views to anon by default
grant select on admin_zones to authenticated;

-- 8. admin_upsert_zone(): create (p_id = null) or update one zone, with its boundary as GeoJSON.
--    Needed because the REST API cannot write a PostGIS geometry from plain JSON.
--    security invoker (the default): the admin policies above still apply on top of the is_admin() check.
--    Returns the zone id. Errors are written for the admin to read in the portal.
drop function if exists public.admin_upsert_zone(uuid, text, text, text, text, jsonb, date, date, text, boolean);
create function public.admin_upsert_zone(
  p_id          uuid,
  p_name        text,
  p_zone_type   text,
  p_authority   text,
  p_rule_text   text,
  p_boundary    jsonb,          -- GeoJSON geometry: {"type":"Polygon"|"MultiPolygon","coordinates":[...]}
  p_active_from date    default null,
  p_active_to   date    default null,
  p_source_url  text    default '',
  p_is_active   boolean default true
) returns uuid
  language plpgsql set search_path = public, extensions
as $$
declare
  g  geometry;
  v_id uuid;
begin
  if not is_admin() then
    raise exception 'Only admins can save zones.' using errcode = '42501';
  end if;
  if coalesce(trim(p_name), '') = '' then raise exception 'Zone name is required.'; end if;
  if coalesce(trim(p_rule_text), '') = '' then raise exception 'Rule text (what the fisher is told) is required.'; end if;
  if coalesce(trim(p_authority), '') = '' then raise exception 'Authority is required (e.g. LLDA, BFAR, LGU).'; end if;
  if p_zone_type not in ('fish_sanctuary','fishpen_belt','fishcage_belt','navigational_lane','other') then
    raise exception 'Zone type "%" is not allowed.', p_zone_type;
  end if;
  if p_active_from is not null and p_active_to is not null and p_active_to < p_active_from then
    raise exception 'Active to (%) is before active from (%).', p_active_to, p_active_from;
  end if;

  begin
    g := st_setsrid(st_geomfromgeojson(p_boundary::text), 4326);
  exception when others then
    raise exception 'The boundary is not valid GeoJSON: %', sqlerrm;
  end;
  if g is null or geometrytype(g) not in ('POLYGON','MULTIPOLYGON') then
    raise exception 'The boundary must be a polygon (got %).', coalesce(geometrytype(g), 'nothing');
  end if;
  if not st_isvalid(g) then
    raise exception 'The polygon is not valid: %. Move the points so the edges do not cross each other.', st_isvalidreason(g);
  end if;
  if st_xmin(g) < -180 or st_xmax(g) > 180 or st_ymin(g) < -90 or st_ymax(g) > 90 then
    raise exception 'The polygon has points outside longitude -180..180 / latitude -90..90.';
  end if;
  g := st_multi(g);   -- the column is MultiPolygon; the phone reads both kinds

  if p_id is null then
    insert into zones (name, zone_type, authority, rule_text, boundary, active_from, active_to, source_url, is_active)
    values (trim(p_name), p_zone_type, trim(p_authority), trim(p_rule_text), g, p_active_from, p_active_to,
            coalesce(trim(p_source_url), ''), coalesce(p_is_active, true))
    returning zones.id into v_id;
  else
    -- updated_at and updated_by are set by the triggers, so the phones download the change on their next sync
    update zones set name = trim(p_name), zone_type = p_zone_type, authority = trim(p_authority),
                     rule_text = trim(p_rule_text), boundary = g, active_from = p_active_from,
                     active_to = p_active_to, source_url = coalesce(trim(p_source_url), ''),
                     is_active = coalesce(p_is_active, true)
    where zones.id = p_id
    returning zones.id into v_id;
    if v_id is null then raise exception 'Zone % was not found.', p_id; end if;
  end if;
  return v_id;
end $$;
revoke all on function public.admin_upsert_zone(uuid, text, text, text, text, jsonb, date, date, text, boolean) from public, anon;
grant execute on function public.admin_upsert_zone(uuid, text, text, text, text, jsonb, date, date, text, boolean) to authenticated;

-- ============================================================================================
-- Step 8f: in-portal admin account creation (only existing admins can add; only owner can remove)
-- ============================================================================================

-- Promote the earliest admin to 'owner' if no owner exists yet (changeable anytime in Supabase).
update public.admins
set role = 'owner'
where user_id = (
  select user_id from public.admins order by created_at asc limit 1
)
and not exists (select 1 from public.admins where role = 'owner');

create or replace function public.is_owner() returns boolean
  language sql stable security definer set search_path = public
as $$
  select exists (select 1 from public.admins where user_id = auth.uid() and role = 'owner');
$$;
revoke all on function public.is_owner() from public;
grant execute on function public.is_owner() to authenticated;

drop function if exists public.admin_add_admin(text, uuid);
create function public.admin_add_admin(
  p_email   text,
  p_user_id uuid default null
) returns void
  language plpgsql security definer set search_path = public
as $$
declare
  v_email   text := lower(trim(coalesce(p_email, '')));
  v_user_id uuid := p_user_id;
begin
  if not is_admin() then
    raise exception 'Only admins can add another admin.' using errcode = '42501';
  end if;
  if v_email = '' or v_email !~ '^[^@\s]+@[^@\s]+\.[^@\s]+$' then
    raise exception 'Enter a valid email address.';
  end if;

  -- If signUp returned an obfuscated id (existing auth user with Confirm Email on), look up the real id by email.
  if v_user_id is not null and not exists (select 1 from auth.users where id = v_user_id) then
    v_user_id := null;
  end if;
  if v_user_id is null then
    select id into v_user_id from auth.users where lower(email) = v_email limit 1;
  end if;
  if v_user_id is null then
    raise exception 'No auth user found for %.', v_email;
  end if;

  insert into public.admins (user_id, email, role)
  values (v_user_id, v_email, 'admin')
  on conflict (user_id) do update set email = excluded.email;
end $$;

drop function if exists public.admin_remove_admin(uuid);
create function public.admin_remove_admin(p_user_id uuid) returns void
  language plpgsql security definer set search_path = public
as $$
declare target_role text;
begin
  if not is_owner() then
    raise exception 'Only the portal owner can remove an admin.' using errcode = '42501';
  end if;
  if p_user_id is null then raise exception 'Missing user id.'; end if;
  if p_user_id = auth.uid() then
    raise exception 'You cannot remove your own account.';
  end if;
  select role into target_role from public.admins where user_id = p_user_id;
  if target_role = 'owner' then
    raise exception 'Owner accounts cannot be removed from the portal.' using errcode = '42501';
  end if;
  delete from public.admins where user_id = p_user_id;
end $$;

revoke all on function public.admin_add_admin(text, uuid) from public, anon;
grant execute on function public.admin_add_admin(text, uuid) to authenticated;
revoke all on function public.admin_remove_admin(uuid) from public, anon;
grant execute on function public.admin_remove_admin(uuid) to authenticated;

-- ============================================================================================
-- Step 8c: advisories page
-- ============================================================================================

-- 9. New advisory fields. Columns are only ADDED (never renamed or removed): the phone sync reads
--    id, title, body, zone_id, species_id, valid_from, valid_to, source_url, is_active, updated_at
--    with select=* and ignores columns it does not know.
--    The source (BFAR Fisheries Administrative Order number or a link) stays in the existing source_url column.
alter table advisories add column if not exists advisory_type text not null default 'general';
alter table advisories add column if not exists authority     text not null default '';   -- BFAR, LLDA, LGU ...

alter table advisories drop constraint if exists advisories_advisory_type_check;
alter table advisories add constraint advisories_advisory_type_check
  check (advisory_type in ('closed_season','size_limit','gear_restriction','invasive_species','general'));

-- valid_to may not be before valid_from. "not valid" = old rows are not re-checked, new saves are.
alter table advisories drop constraint if exists advisories_valid_dates_check;
alter table advisories add constraint advisories_valid_dates_check
  check (valid_from is null or valid_to is null or valid_to >= valid_from) not valid;

-- 10. What the portal's Advisories page reads: every advisory + who changed it last (like admin_zones).
--     security_invoker = only admins see rows. Writes go straight to the advisories table (admin policies above).
create or replace view admin_advisories with (security_invoker = true) as
  select v.id, v.title, v.body, v.advisory_type, v.zone_id, v.species_id, v.valid_from, v.valid_to,
         v.authority, v.source_url, v.is_active, v.updated_at, v.updated_by, a.email as updated_by_email
  from advisories v
  left join admins a on a.user_id = v.updated_by;
revoke all on admin_advisories from anon, public;
grant select on admin_advisories to authenticated;

-- Tell the REST API about the new view and function right away (otherwise it can take a minute).
notify pgrst, 'reload schema';
