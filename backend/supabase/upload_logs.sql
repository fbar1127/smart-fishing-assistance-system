-- Step 5b: phones upload shared logs only through these functions (MLR-016: only with the user's consent).
-- Run AFTER schema.sql and add_log_columns.sql: Dashboard → SQL Editor → New query → paste → Run. Safe to run again.
--
-- Why functions instead of plain table inserts:
--   Before this script the app key (anon) could INSERT any row into identifications and catch_logs, but not
--   update or delete. An upsert (needed so an edited catch replaces its old copy) would need UPDATE + SELECT on the
--   tables, and then anyone with the app key could read or overwrite everybody's rows. So the app key loses all
--   direct access to the two tables, and gets five SECURITY DEFINER functions instead. Each one:
--     - only touches rows whose device_id equals the device_id it was given (the phone's random install id);
--     - checks every input (species 0-44 or null, confidence 0-1, lengths, coordinates, dates);
--     - uses fixed SQL statements only (no table names or SQL built from input).
--   Nobody can list rows through the app key, so nobody can learn another phone's install id from the server.
--   Admins still read everything with the policies in admin_portal.sql (is_admin()).
--
-- Known limits (for the manuscript, security / threats section):
--   1. The install id works like a password for that phone's shared rows. Someone who copies a phone's install id
--      (e.g. from a rooted phone or a backup) could edit or delete that phone's shared rows. There are no user
--      accounts, so the server cannot tell the real phone apart from a copy.
--   2. The app key is inside every APK, so anyone who extracts it can insert junk rows under a new random
--      install id. The input checks keep the rows well-formed, but cannot tell true catches from made-up ones.
--      Admins can review shared data in the portal and remove suspicious rows (by device_id) in the SQL Editor.
--
-- Phone (Room, log/LogRecords.kt) → function parameter:
--   id → p_id, install id (log/InstallId.kt, a random UUID, never a hardware id) → p_device_id,
--   createdAt (epoch ms) → p_created_at / p_caught_at as ISO-8601 UTC, modelName → p_model_version.

-- 1. Remove direct access for the app key. Admin read policies (admin_portal.sql) are not touched.
drop policy if exists add_ident on identifications;
drop policy if exists add_catch on catch_logs;
revoke all on identifications, catch_logs from anon;

-- 1b. Enforce foreign keys on catch_logs -> zones and catch_logs -> identifications.
--     Clean up any orphaned references from earlier uploads before adding the constraints.
update catch_logs c
set zone_id = null
where zone_id is not null
  and not exists (select 1 from zones z where z.id = c.zone_id);

update catch_logs c
set identification_id = null
where identification_id is not null
  and not exists (select 1 from identifications i where i.id = c.identification_id);

do $$
begin
  if not exists (
    select 1 from pg_constraint
    where conrelid = 'public.catch_logs'::regclass and conname = 'catch_logs_zone_id_fkey'
  ) then
    alter table public.catch_logs
      add constraint catch_logs_zone_id_fkey
      foreign key (zone_id) references public.zones(id) on delete set null;
  end if;

  if not exists (
    select 1 from pg_constraint
    where conrelid = 'public.catch_logs'::regclass and conname = 'catch_logs_identification_id_fkey'
  ) then
    alter table public.catch_logs
      add constraint catch_logs_identification_id_fkey
      foreign key (identification_id) references public.identifications(id) on delete set null;
  end if;
end $$;

-- 2. The install id must look like what the app makes (java.util.UUID.toString(): lowercase, with dashes).
create or replace function public.valid_device_id(p_device_id text) returns boolean
  language sql immutable set search_path = public
as $$
  select coalesce(p_device_id ~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$', false);
$$;

-- Shared checks for the location and the time of a log.
create or replace function public.check_log_place_time(p_latitude double precision, p_longitude double precision,
                                                       p_at timestamptz) returns void
  language plpgsql immutable set search_path = public
as $$
begin
  if (p_latitude is null) <> (p_longitude is null) then raise exception 'Latitude and longitude go together.'; end if;
  if p_latitude not between -90 and 90 or p_longitude not between -180 and 180 then
    raise exception 'Location out of range.';
  end if;
  if p_at is null or p_at < timestamptz '2024-01-01' then raise exception 'Date is missing or too old.'; end if;
end $$;

-- 3. upsert_identification(): add or replace one identification of this install.
drop function if exists public.upsert_identification(uuid, text, int, text, real, jsonb, boolean,
                                                     double precision, double precision, text, timestamptz);
create function public.upsert_identification(
  p_id            uuid,
  p_device_id     text,
  p_species_id    int,               -- stable species id 0-44, null for "Not sure"
  p_label         text,
  p_confidence    real,
  p_top3          jsonb,             -- [{"index":<species id or null>,"label":..,"p":..}, ...] (1 to 3 items)
  p_confident     boolean,
  p_latitude      double precision,
  p_longitude     double precision,
  p_model_version text,
  p_created_at    timestamptz
) returns void
  language plpgsql security definer set search_path = public
as $$
declare n int;
begin
  if p_id is null then raise exception 'Missing id.'; end if;
  if not valid_device_id(p_device_id) then raise exception 'Invalid device id.'; end if;
  if p_species_id is not null and p_species_id not between 0 and 44 then raise exception 'Species id must be 0-44.'; end if;
  if p_confidence is null or p_confidence not between 0 and 1 then raise exception 'Confidence must be 0-1.'; end if;
  if p_confident is null then raise exception 'Missing confident.'; end if;
  if length(coalesce(p_label, '')) > 100 then raise exception 'Label too long.'; end if;
  if coalesce(trim(p_model_version), '') = '' or length(p_model_version) > 100 then raise exception 'Invalid model version.'; end if;
  if p_top3 is null or jsonb_typeof(p_top3) <> 'array' or jsonb_array_length(p_top3) not between 1 and 3
     or length(p_top3::text) > 1000 then
    raise exception 'top3 must be a list of 1 to 3 guesses.';
  end if;
  if p_created_at > now() + interval '1 day' then raise exception 'Date is in the future.'; end if;
  perform check_log_place_time(p_latitude, p_longitude, p_created_at);

  insert into identifications (id, device_id, species_id, label, confidence, top3, confident,
                               latitude, longitude, model_version, created_at)
  values (p_id, p_device_id, p_species_id, coalesce(p_label, ''), p_confidence, p_top3, p_confident,
          p_latitude, p_longitude, p_model_version, p_created_at)
  on conflict (id) do update set
    species_id = excluded.species_id, label = excluded.label, confidence = excluded.confidence,
    top3 = excluded.top3, confident = excluded.confident, latitude = excluded.latitude,
    longitude = excluded.longitude, model_version = excluded.model_version, created_at = excluded.created_at
  where identifications.device_id = excluded.device_id;          -- never another install's row
  get diagnostics n = row_count;
  if n = 0 then raise exception 'This log belongs to another install.' using errcode = '42501'; end if;
end $$;

-- 4. upsert_catch_log(): add or replace one catch of this install.
drop function if exists public.upsert_catch_log(uuid, text, int, int, real, text, text,
                                                double precision, double precision, uuid, uuid, timestamptz);
create function public.upsert_catch_log(
  p_id                uuid,
  p_device_id         text,
  p_species_id        int,
  p_quantity          int,
  p_weight_kg         real,
  p_gear              text,          -- one of the gear codes, or null
  p_notes             text,
  p_latitude          double precision,
  p_longitude         double precision,
  p_zone_id           uuid,          -- zone the fisher was inside, or null
  p_identification_id uuid,          -- identification this catch came from, or null
  p_caught_at         timestamptz
) returns void
  language plpgsql security definer set search_path = public
as $$
declare
  n int;
  v_zone_id uuid;
begin
  if p_id is null then raise exception 'Missing id.'; end if;
  if not valid_device_id(p_device_id) then raise exception 'Invalid device id.'; end if;
  if p_species_id is not null and p_species_id not between 0 and 44 then raise exception 'Species id must be 0-44.'; end if;
  if p_quantity is null or p_quantity not between 1 and 100000 then raise exception 'Quantity must be 1-100000.'; end if;
  if p_weight_kg is not null and (p_weight_kg <= 0 or p_weight_kg > 100000) then raise exception 'Weight out of range.'; end if;
  if p_gear is not null and p_gear not in ('hook_and_line','gill_net','fish_trap','cast_net','spear','other') then
    raise exception 'Unknown gear.';
  end if;
  if length(coalesce(p_notes, '')) > 1000 then raise exception 'Notes too long (max 1000).'; end if;
  if p_caught_at > now() + interval '1 day' then raise exception 'Date is in the future.'; end if;
  perform check_log_place_time(p_latitude, p_longitude, p_caught_at);

  -- A bundled offline zone may not exist in this project; resolve to NULL so the FK holds without failing the upload.
  if p_zone_id is not null then
    select id into v_zone_id from zones where id = p_zone_id;
  end if;

  insert into catch_logs (id, device_id, species_id, quantity, weight_kg, gear, notes,
                          latitude, longitude, zone_id, identification_id, caught_at)
  values (p_id, p_device_id, p_species_id, p_quantity, p_weight_kg, p_gear, coalesce(p_notes, ''),
          p_latitude, p_longitude, v_zone_id, p_identification_id, p_caught_at)
  on conflict (id) do update set
    species_id = excluded.species_id, quantity = excluded.quantity, weight_kg = excluded.weight_kg,
    gear = excluded.gear, notes = excluded.notes, latitude = excluded.latitude, longitude = excluded.longitude,
    zone_id = excluded.zone_id, identification_id = excluded.identification_id, caught_at = excluded.caught_at
  where catch_logs.device_id = excluded.device_id;               -- never another install's row
  get diagnostics n = row_count;
  if n = 0 then raise exception 'This log belongs to another install.' using errcode = '42501'; end if;
end $$;

-- 5. Deleting: one identification, one catch, or everything this install shared. Fixed statements only.
--    Deleting a row that is not there (already deleted) is not an error, so the phone can safely retry.
create or replace function public.delete_my_identification(p_id uuid, p_device_id text) returns void
  language plpgsql security definer set search_path = public
as $$
begin
  if not valid_device_id(p_device_id) then raise exception 'Invalid device id.'; end if;
  delete from identifications where id = p_id and device_id = p_device_id;
end $$;

create or replace function public.delete_my_catch_log(p_id uuid, p_device_id text) returns void
  language plpgsql security definer set search_path = public
as $$
begin
  if not valid_device_id(p_device_id) then raise exception 'Invalid device id.'; end if;
  delete from catch_logs where id = p_id and device_id = p_device_id;
end $$;

-- Returns how many rows were deleted ("Also delete what I already shared" in the app's Settings).
create or replace function public.delete_my_logs(p_device_id text) returns int
  language plpgsql security definer set search_path = public
as $$
declare a int; b int;
begin
  if not valid_device_id(p_device_id) then raise exception 'Invalid device id.'; end if;
  delete from catch_logs where device_id = p_device_id;      get diagnostics a = row_count;
  delete from identifications where device_id = p_device_id; get diagnostics b = row_count;
  return a + b;
end $$;

-- 5b. sync_my_logs(): atomic multi-table transaction across catch_logs and identifications.
--     Processes pending deletes, identification upserts, and catch_log upserts in a single PostgreSQL transaction.
drop function if exists public.sync_my_logs(text, uuid[], uuid[], jsonb, jsonb);
create function public.sync_my_logs(
  p_device_id              text,
  p_delete_catches         uuid[] default '{}',
  p_delete_identifications uuid[] default '{}',
  p_identifications        jsonb  default '[]'::jsonb,
  p_catch_logs             jsonb  default '[]'::jsonb
) returns jsonb
  language plpgsql security definer set search_path = public
as $$
declare
  item          jsonb;
  del_catches   int := 0;
  del_idents    int := 0;
  up_idents     int := 0;
  up_catches    int := 0;
begin
  if not valid_device_id(p_device_id) then raise exception 'Invalid device id.'; end if;
  if p_identifications is null or jsonb_typeof(p_identifications) <> 'array' then
    raise exception 'p_identifications must be a JSON array.';
  end if;
  if p_catch_logs is null or jsonb_typeof(p_catch_logs) <> 'array' then
    raise exception 'p_catch_logs must be a JSON array.';
  end if;

  if coalesce(array_length(p_delete_catches, 1), 0) > 0 then
    delete from catch_logs
    where device_id = p_device_id and id = any(p_delete_catches);
    get diagnostics del_catches = row_count;
  end if;

  if coalesce(array_length(p_delete_identifications, 1), 0) > 0 then
    delete from identifications
    where device_id = p_device_id and id = any(p_delete_identifications);
    get diagnostics del_idents = row_count;
  end if;

  for item in select value from jsonb_array_elements(p_identifications) loop
    perform public.upsert_identification(
      (item->>'p_id')::uuid,
      p_device_id,
      nullif(item->>'p_species_id', '')::int,
      item->>'p_label',
      (item->>'p_confidence')::real,
      item->'p_top3',
      (item->>'p_confident')::boolean,
      nullif(item->>'p_latitude', '')::double precision,
      nullif(item->>'p_longitude', '')::double precision,
      item->>'p_model_version',
      (item->>'p_created_at')::timestamptz
    );
    up_idents := up_idents + 1;
  end loop;

  for item in select value from jsonb_array_elements(p_catch_logs) loop
    perform public.upsert_catch_log(
      (item->>'p_id')::uuid,
      p_device_id,
      nullif(item->>'p_species_id', '')::int,
      (item->>'p_quantity')::int,
      nullif(item->>'p_weight_kg', '')::real,
      nullif(item->>'p_gear', ''),
      item->>'p_notes',
      nullif(item->>'p_latitude', '')::double precision,
      nullif(item->>'p_longitude', '')::double precision,
      nullif(item->>'p_zone_id', '')::uuid,
      nullif(item->>'p_identification_id', '')::uuid,
      (item->>'p_caught_at')::timestamptz
    );
    up_catches := up_catches + 1;
  end loop;

  return jsonb_build_object(
    'deleted', del_catches + del_idents,
    'identifications', up_idents,
    'catches', up_catches
  );
end $$;

-- 6. Only the app key may call them (Supabase gives new functions to everyone by default, so revoke first).
revoke all on function public.valid_device_id(text) from public, anon, authenticated;
revoke all on function public.check_log_place_time(double precision, double precision, timestamptz) from public, anon, authenticated;
revoke all on function public.upsert_identification(uuid, text, int, text, real, jsonb, boolean,
  double precision, double precision, text, timestamptz) from public, anon, authenticated;
revoke all on function public.upsert_catch_log(uuid, text, int, int, real, text, text,
  double precision, double precision, uuid, uuid, timestamptz) from public, anon, authenticated;
revoke all on function public.delete_my_identification(uuid, text) from public, anon, authenticated;
revoke all on function public.delete_my_catch_log(uuid, text) from public, anon, authenticated;
revoke all on function public.delete_my_logs(text) from public, anon, authenticated;
revoke all on function public.sync_my_logs(text, uuid[], uuid[], jsonb, jsonb) from public, anon, authenticated;

grant execute on function public.upsert_identification(uuid, text, int, text, real, jsonb, boolean,
  double precision, double precision, text, timestamptz) to anon;
grant execute on function public.upsert_catch_log(uuid, text, int, int, real, text, text,
  double precision, double precision, uuid, uuid, timestamptz) to anon;
grant execute on function public.delete_my_identification(uuid, text) to anon;
grant execute on function public.delete_my_catch_log(uuid, text) to anon;
grant execute on function public.delete_my_logs(text) to anon;
grant execute on function public.sync_my_logs(text, uuid[], uuid[], jsonb, jsonb) to anon;

-- Tell the REST API about the new functions right away.
notify pgrst, 'reload schema';
