-- IsdaYou web admin portal: Dashboard (Step 8e).
-- Run AFTER schema.sql, add_log_columns.sql, admin_portal.sql and upload_logs.sql:
-- Dashboard → SQL Editor → New query → paste → Run. Safe to run more than once. Only adds things, except section 1.
--
-- Privacy rules (MLR-016: fishers chose to share these logs, the portal must not single anyone out):
--   - The browser never receives a device_id or an exact latitude/longitude. Not even admins can read the two log
--     tables through the API any more (section 1). The dashboard gets counts only, from admin_dashboard() below.
--   - The map gets ~1 km grid cells, and only cells with at least 3 catches from at least 2 different phones.
--     (With one test phone the map shows no cells at all: that is this rule working, not a bug.)
--   - Admins can still look at single rows in the Supabase dashboard / SQL Editor (e.g. to remove junk uploads).

-- 1. Close direct reading of the log tables by signed-in users (admins included).
--    Before this, admin_portal.sql let an admin's browser download every row with device_id and exact location.
--    Nothing else depends on it: the portal pages never read these tables, the phone uses the app key (anon), and the
--    upload / delete functions in upload_logs.sql are SECURITY DEFINER (they run as the table owner, not as the caller).
--    "revoke all", not only select: Supabase gives new tables to "authenticated" with every privilege by default.
drop policy if exists admin_select_ident on identifications;
drop policy if exists admin_select_catch on catch_logs;
revoke all on identifications, catch_logs from authenticated;

-- 2. Indexes for the date filter (the dashboard always asks for a date range).
create index if not exists identifications_created_at_idx on identifications (created_at);
create index if not exists catch_logs_caught_at_idx on catch_logs (caught_at);

-- 3. admin_dashboard(): every number on the Dashboard page in one call, as JSON. Aggregates only.
--    p_from / p_to   dates (inclusive) in Philippine time (Asia/Manila), at most 366 days apart
--    p_species_id    one species id (0-44), or null for all species
--    p_hide_test     leave out TEST zones (name or authority starting with "TEST") and every log that was recorded
--                    in a TEST zone (its zone_id) or lies inside one (e.g. the Cebu test area)
--    Identifications count under their best-guess species: species_id, or for "Not sure" (species_id null)
--    the first guess in top3, so the species filter also shows how often the model was unsure about that fish.
drop function if exists public.admin_dashboard(date, date, int, boolean);
create function public.admin_dashboard(
  p_from       date,
  p_to         date,
  p_species_id int     default null,
  p_hide_test  boolean default true
) returns jsonb
  language plpgsql stable security definer set search_path = public, extensions
as $$
declare
  tz     constant text := 'Asia/Manila';
  t_from timestamptz;
  t_to   timestamptz;
  result jsonb;
begin
  if not is_admin() then
    raise exception 'Only admins can see the dashboard.' using errcode = '42501';
  end if;
  if p_from is null or p_to is null then raise exception 'Choose a start and an end date.'; end if;
  if p_to < p_from then raise exception 'The end date (%) is before the start date (%).', p_to, p_from; end if;
  if p_to - p_from > 366 then raise exception 'Choose at most 366 days.'; end if;
  if p_species_id is not null and p_species_id not between 0 and 44 then raise exception 'Species id must be 0-44.'; end if;

  t_from := p_from::timestamp at time zone tz;          -- midnight in Manila
  t_to   := (p_to + 1)::timestamp at time zone tz;      -- end date included

  with test_zones as (
    select z.id, z.boundary from zones z
    where coalesce(p_hide_test, true)
      and (upper(trim(z.name)) like 'TEST%' or upper(trim(z.authority)) like 'TEST%')
  ),
  c as (       -- catches in range, after the filters
    select cl.device_id, cl.species_id, cl.quantity, cl.weight_kg, cl.latitude, cl.longitude, cl.zone_id,
           (cl.caught_at at time zone tz)::date as log_day
    from catch_logs cl
    where cl.caught_at >= t_from and cl.caught_at < t_to
      and (p_species_id is null or cl.species_id = p_species_id)
      and not exists (
        select 1 from test_zones t
        where t.id = cl.zone_id
           or (cl.latitude is not null
               and st_intersects(t.boundary, st_setsrid(st_makepoint(cl.longitude, cl.latitude), 4326))))
  ),
  i0 as (
    select idf.device_id, idf.confidence, idf.confident, idf.latitude, idf.longitude,
           coalesce(idf.species_id,
                    case when jsonb_typeof(idf.top3 -> 0 -> 'index') = 'number'
                         then (idf.top3 -> 0 ->> 'index')::numeric::int end) as guess_id,
           (idf.created_at at time zone tz)::date as log_day
    from identifications idf
    where idf.created_at >= t_from and idf.created_at < t_to
  ),
  i as (       -- identifications in range, after the filters
    select * from i0
    where (p_species_id is null or i0.guess_id = p_species_id)
      and not exists (
        select 1 from test_zones t
        where i0.latitude is not null
          and st_intersects(t.boundary, st_setsrid(st_makepoint(i0.longitude, i0.latitude), 4326)))
  )
  select jsonb_build_object(
    -- false = nobody has shared anything yet (independent of the filters)
    'has_any', exists (select 1 from catch_logs) or exists (select 1 from identifications),

    'summary', jsonb_build_object(
      'catches',         (select count(*) from c),
      'fish',            (select coalesce(sum(c.quantity), 0) from c),
      'kg',              (select round(coalesce(sum(c.weight_kg), 0)::numeric, 1) from c),
      'identifications', (select count(*) from i),
      'not_sure_pct',    (select round(100.0 * count(*) filter (where not i.confident) / nullif(count(*), 0), 1) from i),
      'devices',         (select count(distinct d.device_id)
                          from (select c.device_id from c union select i.device_id from i) d)
    ),

    'per_species', (
      select coalesce(jsonb_agg(x order by x.fish desc, x.catches desc), '[]'::jsonb) from (
        select c.species_id, coalesce(s.common_name, 'Unknown species') as species_name,
               count(*) as catches, sum(c.quantity) as fish, round(coalesce(sum(c.weight_kg), 0)::numeric, 1) as kg
        from c left join species s on s.id = c.species_id
        group by c.species_id, s.common_name
      ) x
    ),

    'per_day', (
      select jsonb_agg(jsonb_build_object('day', g.d::date, 'catches', coalesce(n.catches, 0),
                                          'fish', coalesce(n.fish, 0)) order by g.d)
      from generate_series(p_from::timestamp, p_to::timestamp, interval '1 day') as g(d)
      left join (select c.log_day, count(*) as catches, sum(c.quantity) as fish from c group by c.log_day) n
        on n.log_day = g.d::date
    ),

    -- Catches the phone logged while inside a restricted zone (catch_logs.zone_id = the phone's own
    -- point-in-polygon decision, the same one that warned the fisher). Newest first, at most 500 rows.
    'in_zones', (
      select coalesce(jsonb_agg(x order by x.day desc, x.catches desc), '[]'::jsonb) from (
        select c.zone_id, coalesce(z.name, 'Zone not in database') as zone_name, z.authority,
               c.species_id, coalesce(s.common_name, 'Unknown species') as species_name,
               c.log_day as day, count(*) as catches, sum(c.quantity) as fish
        from c
        left join zones z on z.id = c.zone_id
        left join species s on s.id = c.species_id
        where c.zone_id is not null
        group by c.zone_id, z.name, z.authority, c.species_id, s.common_name, c.log_day
        order by c.log_day desc, count(*) desc
        limit 500
      ) x
    ),

    -- 0.01° cells (about 1.1 km at Laguna de Bay). Only the cell's edges and counts leave the database.
    'grid', (
      select coalesce(jsonb_agg(jsonb_build_object(
               'south', round(x.gy * 0.01, 2), 'west', round(x.gx * 0.01, 2),
               'north', round((x.gy + 1) * 0.01, 2), 'east', round((x.gx + 1) * 0.01, 2),
               'catches', x.catches, 'fish', x.fish)), '[]'::jsonb)
      from (
        select floor(c.latitude / 0.01)::numeric as gy, floor(c.longitude / 0.01)::numeric as gx,
               count(*) as catches, sum(c.quantity) as fish
        from c
        where c.latitude is not null and c.longitude is not null
        group by 1, 2
        having count(*) >= 3 and count(distinct c.device_id) >= 2     -- privacy rule
      ) x
    ),

    -- Model check: is the classifier unsure more often for some weeks or species?
    'model_weekly', (
      select coalesce(jsonb_agg(x order by x.week), '[]'::jsonb) from (
        select date_trunc('week', i.log_day)::date as week, count(*) as identifications,
               round(avg(i.confidence)::numeric, 3) as avg_confidence,
               round(100.0 * count(*) filter (where not i.confident) / count(*), 1) as not_sure_pct
        from i group by 1
      ) x
    ),
    'model_species', (
      select coalesce(jsonb_agg(x order by x.identifications desc), '[]'::jsonb) from (
        select i.guess_id as species_id, coalesce(s.common_name, 'Unknown species') as species_name,
               count(*) as identifications, round(avg(i.confidence)::numeric, 3) as avg_confidence,
               round(100.0 * count(*) filter (where not i.confident) / count(*), 1) as not_sure_pct
        from i left join species s on s.id = i.guess_id
        group by i.guess_id, s.common_name
      ) x
    )
  ) into result;

  return result;
end $$;
revoke all on function public.admin_dashboard(date, date, int, boolean) from public, anon;
grant execute on function public.admin_dashboard(date, date, int, boolean) to authenticated;

-- Tell the REST API about the new function right away.
notify pgrst, 'reload schema';
