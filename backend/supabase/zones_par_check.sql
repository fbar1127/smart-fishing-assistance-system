-- IsdaYou: block zones outside the Philippine Area of Responsibility (PAR, as published by PAGASA).
-- Run AFTER schema.sql and admin_portal.sql: Dashboard → SQL Editor → New query → paste → Run. Safe to run more than once.
--
-- A trigger, not a CHECK constraint, so zones already in the table are NOT rejected when this is installed.
-- It runs when a zone is added or its boundary changes (portal: admin_upsert_zone in admin_portal.sql, or SQL).
-- Changing only other columns (e.g. activate / deactivate) still works for every zone.
-- The error is raised with the default code (P0001), so the portal shows the message exactly as written below.

-- 1. The PAR polygon (lon lat order, closed).
create or replace function public.par_boundary() returns geometry(Polygon, 4326)
  language sql immutable set search_path = public, extensions
as $$
  select st_geomfromtext('POLYGON((115 5, 115 15, 120 21, 120 25, 135 25, 135 5, 115 5))', 4326)::geometry(Polygon, 4326);
$$;

-- 2. Reject a new or changed boundary that is not fully inside PAR (points on the PAR line count as inside).
create or replace function public.zones_par_check() returns trigger
  language plpgsql set search_path = public, extensions
as $$
begin
  if new.boundary is not null and not st_coveredby(new.boundary, par_boundary()) then
    raise exception 'Zone must be fully inside the Philippine Area of Responsibility (PAR).';
  end if;
  return new;
end $$;

drop trigger if exists t_zones_par_check on zones;
create trigger t_zones_par_check
  before insert or update of boundary on zones
  for each row execute function zones_par_check();

-- 3. For review only: existing zones that are NOT inside PAR. Nothing is deleted or changed.
--    An empty result means every zone is inside PAR.
select z.id, z.name, z.is_active
from zones z
where z.boundary is not null and not st_coveredby(z.boundary, par_boundary())
order by z.name;
