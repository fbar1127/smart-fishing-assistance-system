-- IsdaYou web admin portal: Catch hotspots (where each species is caught most).
-- Run AFTER dashboard.sql (which itself runs after schema.sql, add_log_columns.sql, admin_portal.sql and upload_logs.sql):
-- Dashboard → SQL Editor → New query → paste → Run. Safe to run more than once.
-- For real deployments call it with p_min_devices = 3. The portal's Catch hotspots page reads the value it sends from
-- VITE_HOTSPOT_MIN_DEVICES (default 3 when not set); 1 is only this function's default, for testing with one phone.
--
-- Privacy rules (MLR-016, same as dashboard.sql): the browser never receives a device_id or an exact location.
--   - Catches are grouped into 0.01° grid cells (about 1 km); only the cell CENTER leaves the database.
--   - Cells shared by fewer than p_min_devices different phones are dropped.
--   - Only counts are returned: never device_id, notes, or the raw latitude/longitude.

-- catch_hotspots(): one row per ~1 km cell with at least one shared catch that has a location.
--   p_species_id   one species id (0-44), or null = all species together (species_id is then null in every row)
--   p_from / p_to  optional time range: caught_at >= p_from and caught_at < p_to; null = no limit on that side
--   p_min_devices  drop cells with fewer different phones than this (at least 1)
drop function if exists public.catch_hotspots(int, timestamptz, timestamptz, int);
create function public.catch_hotspots(
  p_species_id  int         default null,
  p_from        timestamptz default null,
  p_to          timestamptz default null,
  p_min_devices int         default 1
) returns table (
  species_id int,
  cell_lat   double precision,
  cell_lon   double precision,
  catches    bigint,
  fish       bigint,
  devices    bigint
)
  language plpgsql stable security definer set search_path = public
as $$
#variable_conflict use_column
begin
  if not is_admin() then
    raise exception 'Only admins can see catch hotspots.' using errcode = '42501';
  end if;
  if p_species_id is not null and p_species_id not between 0 and 44 then raise exception 'Species id must be 0-44.'; end if;
  if p_from is not null and p_to is not null and p_to < p_from then
    raise exception 'The end (%) is before the start (%).', p_to, p_from;
  end if;

  return query
  select p_species_id,
         -- cell = floor(x / 0.01) * 0.01 + 0.005: the center of the 0.01° square the catch lies in
         round((floor(cl.latitude / 0.01) * 0.01 + 0.005)::numeric, 3)::double precision,
         round((floor(cl.longitude / 0.01) * 0.01 + 0.005)::numeric, 3)::double precision,
         count(*),
         coalesce(sum(cl.quantity), 0)::bigint,
         count(distinct cl.device_id)
  from catch_logs cl
  where cl.latitude is not null and cl.longitude is not null
    and (p_species_id is null or cl.species_id = p_species_id)
    and (p_from is null or cl.caught_at >= p_from)
    and (p_to is null or cl.caught_at < p_to)
  group by 2, 3
  having count(distinct cl.device_id) >= greatest(coalesce(p_min_devices, 1), 1);   -- privacy rule
end $$;
revoke all on function public.catch_hotspots(int, timestamptz, timestamptz, int) from public, anon;
grant execute on function public.catch_hotspots(int, timestamptz, timestamptz, int) to authenticated;

-- Tell the REST API about the new function right away.
notify pgrst, 'reload schema';
