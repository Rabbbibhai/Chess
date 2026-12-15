# DAWG IT

Android multiplayer drawing + voting party game. Lives in the same repo and the same Supabase project as the other app,
fully namespaced (`dg_*` tables/functions, `dg-drawings` bucket) so nothing existing is touched.

## What's in here

| Path | What |
| --- | --- |
| `dawg-it/app` | Kotlin + Jetpack Compose app (OkHttp, Coil; no heavy SDKs) |
| `.github/workflows/dawg-android.yml` | Builds the APK on every push to `dawg-it` (artifact + release) |
| `.github/workflows/dawg-cleanup.yml` | Deletes expired drawing files from Storage every 3 hours |

## Backend (already applied to the shared Supabase project)

Migrations `dawg_it_schema_v1` and `dawg_it_cleanup_cron`:

* **Server-authoritative game.** Clients can't write game tables at all. Everything goes through `SECURITY DEFINER` RPCs
  (`dg_create_room`, `dg_join_room`, `dg_start_game`, `dg_begin_upload`, `dg_submit_drawing`, `dg_submit_votes`, `dg_state`, ...).
  Scores, ranks, phase changes and timers are computed in Postgres.
* **Phase machine without timers.** Any `dg_state` poll advances a due phase (lazy + idempotent, row-locked).
* **Anti-cheat.** RLS on every table, no client policies on drawings/votes; self-votes blocked (RPC + trigger); one drawing
  per player per round; votes are all-or-nothing and one-shot; results hidden until the round ends; rate limits via the existing
  `rate_limit_log` (5 rooms/hour, 30 joins/10 min).
* **Anonymous voting.** Storage paths use a random drawing id (not the user id); gallery order is shuffled per voter.
* **Storage.** Private bucket `dg-drawings`: 200 KB cap, `image/webp` + `image/png` only, upload allowed only to a path the
  server reserved for you during the drawing phase. Drawings are ~480x480 lossy WebP (typically 15-50 KB).
* **Reuses** `profiles`, `friendships`, `avatars` bucket, `is_admin()` from the existing app (friends are shared between apps).

### Resource safety (shared free tier)

* Clients poll one small JSON (`dg_state`) every 2 s (slower in background / data-saver). No Realtime channels are open, so the
  free-tier Realtime connection quota is untouched.
* `pg_cron` job `dg-cleanup` runs every 15 min: deletes rooms idle > 6 h (never ones with a player seen in the last 10 min),
  drawings older than 24 h, old rounds (only the previous 2 rounds are kept while a game runs), history beyond 50 per user,
  stale rate-limit rows, and expired guest accounts (anonymous, 30 days idle, no stats, no friends, no library data).
* Deleted drawings are queued in `dg_file_trash`; orphaned files are queued too. The GitHub workflow empties that queue via the
  Storage API (SQL can't delete the underlying files).

## One-time setup you need to do

1. **Supabase -> Authentication -> Sign In / Providers -> enable "Allow anonymous sign-ins"** (guest accounts).
2. **Check the "before user created" auth hook.** The shared project has a hook (`hook_before_user_created`) that limits
   sign-ups per IP. If it is enabled in Authentication -> Hooks, friends on the same Wi-Fi can't all create guest accounts.
   Disable it, or raise `max_per_ip`, if you want party play on one network.
3. **GitHub secret** `SUPABASE_SERVICE_ROLE_KEY` (Settings -> Secrets -> Actions) for the cleanup workflow. It is never put in the APK.
4. Optional: `SUPABASE_URL` / `SUPABASE_ANON_KEY` secrets override the built-in defaults (the anon key is public by design).

## Building

Push to `dawg-it` -> Actions -> **Build DAWG IT APK** -> download the `DawgIt-apk` artifact (also attached to a GitHub release).
First run generates the signing key (`dawg-it/keystore/dawgit.jks`) and commits it, same approach as the other app.

## Adding inspiration images (no APK update)

Sign in with an admin profile -> Home -> **Admin**, or insert rows into `dg_images`
(`url` https only, `category`, `description`). The app ships with 12 placeholder landscape images - replace/add memes there.

## Known gaps / next steps

* Realtime is polling-based on purpose (see above). Firebase push is not configured (needs your `google-services.json`);
  notifications are local (round start / voting / results) while the app process is alive.
* Google Drive storage was not used; Supabase Storage with the clean-up queue is the storage layer.
