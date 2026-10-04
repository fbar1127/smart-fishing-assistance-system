# IsdaYou web admin portal

A small website where admins edit the data in our Supabase database (species and restricted zones now;
advisories and a dashboard in Step 8c). Phones pick up the changes through their normal sync, because every save updates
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

1. SQL Editor → run `backend/supabase/admin_portal.sql` (safe to run again).
2. Authentication → Sign In / Providers → turn **off** "Allow new users to sign up",
   so nobody can create an account from the website.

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
5. Supabase → **Authentication → URL Configuration** → set **Site URL** to that Vercel address and save.

`vercel.json` sends every path to `index.html`, so refreshing a page does not show a 404.
`index.html` has `<meta name="robots" content="noindex, nofollow">`, so search engines do not list the admin site.
