# IsdaYou web admin portal

A small website where admins edit the data in our Supabase database (species, restricted zones, advisories) and see
a read-only dashboard of the logs fishers chose to share (Step 8e). Phones pick up the changes through their normal sync, because every save updates
`updated_at`.

React + Vite + TypeScript + supabase-js. Security is done by Row Level Security in
`backend/supabase/admin_portal.sql`, so the website only needs the **publishable (anon) key**.
Never put the secret / service_role key in this folder.

## Run it on your PC

Needs Node.js 20 or newer (`node --version`).

1. Copy `.env.example` to `.env.local` and fill in both values from Supabase → Project Settings → API
   (Project URL and the publishable / anon public key). `.env.local` is ignored by Git.
2. In this folder:

   ```bash
   npm install
   npm run dev
   ```

3. Open http://localhost:5173 and sign in.

`npm run build` type-checks and builds the site into `dist/` (used for deployment, see below).

## One-time Supabase setup

1. SQL Editor → run `backend/supabase/admin_portal.sql`, then `backend/supabase/dashboard.sql` (both safe to run again).
2. Authentication → Sign In / Providers → turn **off** "Allow new users to sign up",
   so nobody can create an account from the website.
3. Authentication → **URL Configuration** (needed for "Forgot password?"):
   - **Site URL:** `https://isdayou-admin.vercel.app`
   - **Redirect URLs** → Add URL, both of these:
     - `http://localhost:5173/reset-password`
     - `https://isdayou-admin.vercel.app/reset-password`

   The reset email links back to `/reset-password` on the site it was requested from. If that address is not in the
   list, Supabase sends the user to the Site URL instead (the portal still shows the reset page then).
   Optional: Authentication → Emails → "Reset Password" template, to change the email text.

## Add an admin

1. Authentication → Users → **Add user → Create new user**: email + password, tick **Auto Confirm User**.
2. SQL Editor → run (with that email):

   ```sql
   insert into admins (user_id, email)
   select id, email from auth.users where email = 'name@example.com'
   on conflict (user_id) do nothing;
   ```

To remove an admin: `delete from admins where email = 'name@example.com';`
(they can still sign in, but the portal signs them out and the database refuses their edits).

A user who signs in but is not in `admins` sees "Not an admin account".

## Password reset

- **Login → "Forgot password?"** → enter the email → **Send Reset Link**. The page always says
  "If this email belongs to an admin, a reset link was sent", so it never reveals which emails are admin accounts.
  Supabase's free email service sends only a few emails per hour; too many requests show a "wait" message.
- The email link opens **/reset-password** with a short-lived recovery session. Only the reset form is shown
  (never the admin pages): new password + confirm, at least 8 characters. After saving, the portal signs out and goes
  back to login with "Password changed".
- Opening /reset-password without a valid link (typed in, used twice, or expired) goes back to login with
  "This reset link is invalid or has expired".
- There is **no sign-up and no "Remember me"**: supabase-js keeps the session in the browser until Log out, and making
  that a per-login choice would need a custom storage setup. Use Log out on shared computers.

## Design

IsdaYou theme (Troy, design-portal, with Diana's agreement). Visual only: no change to data, queries or RLS.

- **Colours** are CSS variables in one place, the top of `src/styles.css`: Navy `#143D6B` (primary buttons, headings),
  Ocean Blue `#1E6BA8` (links, active), Teal `#0F9D8E` (accents, success), Aqua `#4CCBC6` (decoration only),
  Light Blue `#EAF4FB` (page), Gray `#6B7280` (secondary text on white), Dark Navy `#0B2E4A` (sidebar).
  Charts and map shapes cannot read CSS variables, so they use the same values from `src/theme.ts`.
- **Contrast (WCAG AA):** Teal and Aqua are too light for small text on white, so success text uses a darker teal
  (`#0B7A6E`), and gray text on the light blue page uses `#5B6472`.
- **Zones stay orange** on both maps on purpose: it stands out on the blue lake and the blue theme.
- **Fonts:** Poppins (headings) and Inter (text), self-hosted from the `@fontsource` npm packages (no Google request).
  Licence: SIL Open Font License 1.1, copies in `public/fonts/`.
- **Logo files:** originals in `design/logo/` (repo root). The portal uses smaller copies in `public/`:
  `logo-full.png` (login card), `symbol-white.png` (sidebar), `favicon.png`, `apple-touch-icon.png`.
- The waves and the bangka on the login pages are inline SVG in `src/pages/AuthShell.tsx`.
- Phones: below 900 px the sidebar becomes a top bar with tabs.

## Zones page (Step 8b)

Map (OpenStreetMap via react-leaflet, no API key) with all zones: active ones solid orange, inactive ones dashed grey.

- **New zone**: click the corners on the map, click the first corner again to finish, then fill in the form.
- **Edit shape**: drag a corner, drag a small middle marker to add a corner, right-click a corner to remove it.
  Edges may not cross (the map refuses it, and the database checks it again with `ST_IsValid`).
- Shapes are saved through the database function `admin_upsert_zone` (in `admin_portal.sql`), because the REST
  API cannot write a PostGIS geometry directly. After pulling this step, **run `admin_portal.sql` again**.
- **No delete**: phones only download rows changed since their last sync, so they never see a deleted zone.
  Retire a zone with **Deactivate** (`is_active = false`).
- Only draw boundaries from an official source (LLDA ZOMAP, BFAR, LGU ordinance) and put it in "Source".

## Dashboard page (Step 8e)

Read-only overview of the identifications and catches that fishers **chose to share** (sharing is off until a fisher
turns it on in the app, MLR-016). Nothing on this page can be edited or deleted.

- **Filters:** date range (default: the last 30 days, counted in Philippine time), one species or all, and
  **Hide TEST data** (on by default). Hide TEST leaves out zones whose name or authority starts with "TEST" and every
  log recorded in or inside such a zone (for example the Cebu test area).
- **Summary cards:** catches, fish caught, total weight (only catches where a weight was entered), identifications,
  % "Not sure", and how many phones shared logs in the range.
- **Catches per species** (fish count and kg, two charts in the same order) and **catches per day**.
- **Catches inside restricted zones:** date, zone, authority, species and counts. The zone is the one the phone found
  the fisher inside when the catch was logged (the same check that showed the warning). "Zone not in database" = a
  zone bundled in the app that is not in Supabase.
- **Map:** where catches are logged, as grid cells, with the zones on top (same colours as the Zones page).
- **Model check:** "Not sure" rate and average confidence per week and per species. "Not sure" results count under
  the model's best guess, so a species with a high "Not sure" rate is one the model struggles with.

**Setup:** after pulling this step, run `backend/supabase/dashboard.sql` in the SQL Editor. Until then the page shows
an error saying the function `admin_dashboard` was not found.

### Privacy

- All counting happens in the database, in `admin_dashboard()` (`dashboard.sql`). It refuses anyone who is not in
  `admins` and returns **counts only**: never a `device_id` (install id) and never an exact latitude/longitude.
- `dashboard.sql` also removes the admins' old direct read access to `identifications` and `catch_logs`, so not even
  an admin's browser can download single rows through the API. Admins can still look at rows in the Supabase dashboard
  (e.g. to remove junk uploads by `device_id`).
- The map shows ~1 km cells (0.01° × 0.01°), never single points. A cell is shown only if it has **at least 3 catches
  from at least 2 different phones**, so one fisher's favourite spot cannot be found.
  **With only one test phone the map shows no cells at all — that is the privacy rule working, not a bug.**
  Test the map with two or more phones (each with sharing on) logging at least 3 catches in the same area.
- Known limit: by changing the date range or species very finely, an admin could compare totals and guess a little
  more than one cell shows. Admins are trusted staff (BFAR/LGU/LLDA); the rule protects against casual exposure.

## Deploy (Vercel)

Free **Hobby** plan, connected to our GitHub repo. Every push to `main` redeploys the site; other branches and pull
requests get their own preview address.

1. vercel.com → **Add New… → Project** → import this GitHub repo.
2. Settings for the project:

   | Setting | Value |
   |---|---|
   | Root Directory | `web-admin` |
   | Framework Preset | Vite |
   | Build Command | `npm run build` |
   | Output Directory | `dist` |

3. **Environment Variables** (same values as your `.env.local`, from Supabase → Project Settings → API):
   - `VITE_SUPABASE_URL` = the Project URL
   - `VITE_SUPABASE_ANON_KEY` = the publishable / anon public key

   These are built into the JavaScript that every visitor downloads, so they must be the **public** key only.
   Never add the secret / service_role key to Vercel. If you change a variable later, redeploy so it takes effect.
4. **Deploy**, then copy the address Vercel gives you (for example `https://isdayou-admin.vercel.app`).
5. Supabase → **Authentication → URL Configuration** → set **Site URL** to that Vercel address, add the two
   `/reset-password` Redirect URLs (see One-time Supabase setup), and save.

`vercel.json` sends every path to `index.html`, so refreshing a page (or opening `/reset-password` and
`/forgot-password` from a link) does not show a 404.
`index.html` has `<meta name="robots" content="noindex, nofollow">`, so search engines do not list the admin site.
