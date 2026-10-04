# IsdaYou web admin portal

A small website where admins edit the data in our Supabase database (species now; zones, advisories and a
dashboard in later steps). Phones pick up the changes through their normal sync, because every save updates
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

`npm run build` type-checks and builds the site into `dist/` (used for deployment in Step 8d).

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
