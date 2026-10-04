-- Step 4: columns for the phone's catch and identification logs that schema.sql did not have yet.
-- Run once in Supabase: Dashboard → SQL Editor → New query → paste → Run. Safe to run again.
-- Only adds columns, so rows already uploaded stay as they are. Nothing uploads before Step 5b (with consent, MLR-016).
--
-- Phone (Room, log/LogRecords.kt) → Supabase column. Same names, except:
--   created_at is epoch ms on the phone → sent as an ISO-8601 timestamp; catches send it as caught_at.
--   device_id = the random install id (log/InstallId.kt), never a hardware id.

-- The model's best-guess label (also for "Not sure", where species_id is null).
alter table identifications add column if not exists label text not null default '';

-- Fishing gear (optional). Codes match the Gear list in the app.
alter table catch_logs add column if not exists gear text
  check (gear in ('hook_and_line','gill_net','fish_trap','cast_net','spear','other'));

-- The active zone the fisher was inside when logging the catch (offline point-in-polygon on the phone).
-- No foreign key: a bundled zone may not exist in this project, and the upload must not fail because of it.
alter table catch_logs add column if not exists zone_id uuid;

-- The identification this catch came from ("Log this catch"). No foreign key: the two may upload in either order.
alter table catch_logs add column if not exists identification_id uuid;
