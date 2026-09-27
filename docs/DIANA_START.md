# Diana — Start Here (from scratch)

Your part of IsdaYou: **the data, the online database, and later the catch log.**
You work on your laptop, in your own files, so you and Troy never edit the same file.

| When | What you do |
|---|---|
| **Now (this week)** | A. Accounts → B. Install tools → C. Get the repo → D. Set up Supabase → E. Fill in species.json → F. Load species into Supabase → G. Make one TEST zone |
| **Next week (3–9 Oct)** | Step 4: the catch and identification log (see `docs/BUILD_PLAN.md`) |
| **Week of 10 Oct** | Step 5b: uploading logs with the user's consent |

---

## A. Accounts (15 min)

1. **GitHub**: sign up at github.com if you don't have an account. Send your **username** to Troy.
   Troy adds you: repo → **Settings → Collaborators → Add people**. Accept the invite from your email.
2. **Supabase**: sign up at **supabase.com** with your GitHub account (free plan).
3. **Claude**: Claude Code (the coding assistant) needs a paid Claude plan. Tell Troy whether you have one.
   You don't need it for sections B–G. For Step 4 you can either use your own plan, or code together with Troy on his PC.

## B. Install these (about 1 hour; do Android Studio last, it's big)

| Tool | Get it from | Why |
|---|---|---|
| Git | git-scm.com → Download for Windows (keep all defaults) | Version control |
| GitHub Desktop | desktop.github.com | Easy commit/push without commands |
| VS Code | code.visualstudio.com | Editing `species.json` and SQL |
| Python 3.11 | python.org → Downloads → 3.11.x. **Tick "Add python.exe to PATH"** on the first screen | Runs the species seeder script |
| Android Studio | developer.android.com/studio | Needed next week for Step 4 |
| Claude desktop app | claude.ai/download | Only if you have a paid plan |

## C. Get the project (5 min)

1. Open **GitHub Desktop** → sign in → **File → Clone repository** → pick `fbar1127/smart-fishing-assistance-system` → **Clone**.
2. Read `CLAUDE.md` (the project rules) and `docs/BUILD_PLAN.md` (the plan). Both are short.

**Git rule:** never work on `main`. For each task: **Branch → New branch** (e.g. `step-2-species`) → make changes →
**Commit** → **Publish/Push** → **Create Pull Request** on GitHub → Troy approves → merge.
Before you start each day: **Fetch origin → Pull**.

## D. Set up the online database (20 min)

1. supabase.com → **New project**. Name `isdayou`, region **Southeast Asia (Singapore)**, create a database password and **write it down**.
2. Wait ~2 minutes until the project is ready.
3. Left menu → **SQL Editor → New query**. In VS Code, open `backend/supabase/schema.sql`, copy all of it, paste it into Supabase, and click **Run**.
   You should see "Success. No rows returned".
4. Left menu → **Table Editor**. Check that you see: `species`, `zones`, `advisories`, `identifications`, `catch_logs`.
5. **Project Settings → API** (or **API Keys**): copy the **Project URL** and the **anon / publishable key**.
   Send both to Troy **privately** (chat, not GitHub). Never paste them into any file in the repo; the repo is public.
   Never share the **service_role / secret key** or the database password with anyone.

## E. Fill in the species library (the main job this week)

File: `mobile-app/app/src/main/assets/species.json` (open it in VS Code). It has 31 entries, one per fish.

For each fish, fill in the empty fields. Jake and Franc can do the research, and you type it in.

```json
{
  "index": 20,
  "commonName": "Mudfish",
  "scientificName": "Channa striata",
  "localNames": ["dalag", "haluan"],
  "description": "Long, dark, snake-like head ... (1–3 short sentences)",
  "habitat": "Freshwater lakes, rivers, rice fields ...",
  "averageSize": "30–60 cm",
  "advisoryType": "none",
  "advisoryText": "",
  "source": "https://... (where the facts came from)"
}
```

Rules:
- **Do not change `index` or `commonName`.** They must match the model's `labels.txt` exactly.
- `advisoryType` stays `"invasive"` for **Janitor Fish** and **Knifefish** and `"none"` for the rest.
  For those two, write a short `advisoryText`, e.g. what fishers are advised to do when they catch one, **with a source** (LLDA/BFAR).
- Every fact needs a `source` (FishBase, BFAR, LLDA, a textbook). Don't make anything up.
- Keep the quotes, commas and brackets exactly like the example. VS Code underlines mistakes in red.
- For Mudfish (index 20) use scientificName "Channa striata" and localNames ["dalag", "haluan"], with the FishBase page for Channa striata as the source.

**Check it in the app** (after Android Studio is installed): open the `mobile-app` folder, press ▶ on the emulator, open the **Library** tab, and search a local name.

Commit on branch `step-2-species` → push → Pull Request.

## F. Load the species into Supabase (10 min, after E is done)

1. Open **Command Prompt** (not PowerShell) in the repo folder: in GitHub Desktop, **Repository → Open in Command Prompt**.
2. Run:
   ```
   set PYTHONUTF8=1
   python backend\supabase\seed_species.py > seed.sql
   ```
3. Open `seed.sql` in VS Code, copy all of it, paste it into Supabase **SQL Editor**, and click **Run**.
4. **Table Editor → species** should now show 31 rows. Delete `seed.sql` afterwards; don't commit it.
   Re-run these steps whenever `species.json` changes.

## G. Make one TEST zone for Troy (15 min)

Troy needs a zone to walk in and out of when testing the map next week.

1. Ask Troy where he will test (for example his street or the school). Use a place you both agree on.
2. Go to **geojson.io** → zoom to that place → draw a rectangle with the polygon tool (about one block big).
3. On the right panel, copy only the `"geometry"` part: `{"type":"Polygon","coordinates":[...]}`.
4. Open `backend/supabase/add_zone_template.sql`, paste the geometry where it says `PASTE GEOMETRY HERE`, set the name to
   `TEST — Troy test area`, keep `fish_sanctuary`, and run it in the Supabase **SQL Editor**.
5. Also send the same geometry text to Troy, because the app bundles a copy for offline use.

Real zones come later: Jake and Franc look for official maps (LLDA ZOMAP fishpen/fishcage belts, fish sanctuaries from BFAR or LGU ordinances).
Encode only zones that come from an official source, and put the link in `source_url`.

---

## Done this week when…
- [ ] Troy has your GitHub username and you accepted the invite
- [ ] Supabase has the 5 tables; Troy has the URL and anon key
- [ ] `species.json` has all 31 fish filled in with sources (merged via Pull Request)
- [ ] Supabase `species` table shows 31 rows
- [ ] One TEST zone exists in Supabase and Troy has its geometry
- [ ] Android Studio is installed and the app runs on the emulator

Stuck? Screenshot the error and send it to Troy (he can ask Claude).
