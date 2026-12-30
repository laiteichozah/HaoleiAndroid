# Haolei architecture

Offline-first English ⇄ Mara dictionary. **The local database is the product; the network only improves it.**

```
Screen (Compose) → ViewModel → Repository → Room DAO ─┐
                                     └────→ DictionaryRemote (Retrofit) ← SyncEngine ← WorkManager
```

## Packages (`org.marareih.haolei`)

| Package | Responsibility |
|---|---|
| `domain/text`, `domain/search`, `domain/learning` | Pure Kotlin, no Android: text folding, the Mara/English alphabets, search-query parsing & ranking, typo suggestions, SM-2, streaks, the flashcard session state machine. Fully unit-tested. |
| `data/local` | Room: entities, DAOs, migrations, `DictionaryWriter` (the only writer of dictionary tables), `BundledDictionary`, `DatabaseRecovery`, `DictionaryInitializer`. |
| `data/remote` | Retrofit service, DTOs (never leave this package), `DictionaryRemote` interface, error model. |
| `data/repository` | Search, dictionary reads, learning, user data, suggestions, backup, preferences. |
| `sync` | `SyncEngine`, `SyncManager` (WorkManager), `SyncWorker`, status, notifications, reminders. |
| `core/network` | Connectivity as a `StateFlow`. |
| `ui/*` | Screens + ViewModels; `ui/components` and `ui/theme` hold the design system. |
| `widget` | Glance Word-of-the-Day: draws the word the server chose (saved on the phone); a background job asks the server first. |

## Offline first — fresh install

1. The APK contains `assets/databases/haolei_seed.db`, a complete Room database (schema, indices, FTS, search terms).
2. On first open `Room.createFromAsset` copies it into place. **No network is involved.**
3. `DictionaryInitializer` verifies it (`quick_check`), rebuilds derived search data if the indexing version changed,
   and merges a *newer* bundled dataset into an *existing* install (`BundledDictionary`; never downgrades rows).
4. If the file cannot be opened (corrupt, or too old for any migration) it is **quarantined — never deleted**, rebuilt
   from the asset, and the user's personal tables are copied across (`DatabaseRecovery`).

Refresh the shipped dictionary with `python tools/build_seed_db.py <snapshot.json.gz> --sha256 … --label … --version N --complete`
(the file `GET /api/snapshot` points at; see the script's docstring). It builds from Room's exported schema JSON, so the asset cannot drift from the entities;
`SeedDatabaseTest` fails if it does, and also checks that the Python and Kotlin search indexers agree.

## Sync

* Cursor = the **server's** change clock (`data_updated_at`), stored in `sync_state` in the same transaction as the data.
* No cursor (or an empty/partial dictionary) → full snapshot (verified by SHA-256, streamed), merged non-destructively. Cursor →
  a cheap `/api/version` probe, then a keyset-paged delta; `410 resync_required` → snapshot. See `BACKEND_CONTRACT.md`.
* Everything fetched is validated first, then applied in **one** Room transaction (entries, meanings, search terms,
  deletions, cursor). Any failure leaves the previous dictionary untouched; re-delivery is harmless.
* `INSERT OR REPLACE` is never used on entries or meanings: REPLACE deletes the row first and the foreign-key cascade
  would wipe the entry's meanings (the root cause of the original "delta skips meanings" bug); FTS triggers also do not
  fire for REPLACE.
* **New words download automatically in the background.** The scheduled `SyncWorker` calls `SyncEngine.sync(SCHEDULED)` and installs whatever
  the server has, with no dialog and no question (Wi-Fi only / battery constraints from Settings still apply). The opt-in notification only
  reports a significant update after it was installed.
* **Credits (About screen)** are not part of the dictionary: `CreditsRepository` keeps the list from `GET /api/credits` and its pictures
  in private files (`credits/credits.json`, `credits/images/<sha-256>`), shows them from there (so About works offline) and refreshes
  them at app start, in the background sync job and when About opens (at most once in 15 minutes, never throws, a failure changes
  nothing). The list is replaced only when its `updated_at` differs; pictures are fetched once per address (the address carries the
  picture's version). `ApiMapping.credits` accepts only https links and pictures from the API's own host. See `BACKEND_CONTRACT.md`.
* WorkManager: one unique periodic job + one unique catch-up job, constraints from Settings (Wi-Fi only, battery not
  low), exponential back-off, capped attempts, no retry of permanent errors. "Update now" calls the engine directly.
* Personal data lives in tables with **no foreign key into the dictionary**, so no sync can cascade it away.

## Search

`search_terms` holds one row per headword/translation per direction with a folded form, an index letter and a sort key.
Prefix and exact lookups are index range scans (so `%`/`_` typed by a user are literal); definitions and examples use an
FTS4 `unicode61` index (accent-folding); typo suggestions only run when nothing matched. Ranking:
exact → prefix → later-word → definition → example → approximate, other-language results below same-language ones.

Mara order: `A AW Y B CH D E F H I K L M N NG Ô O P R S T U V Z`. AW/CH/NG are single letters; Ô is distinct from O;
other accents (e.g. Â) are ignored for ordering.

## Links from the website (Android App Links)

`https://dic.marareih.org/word/en/<term>` and `/word/mrh/<term>` open the word in the app once the domain is verified (the manifest filter
claims exactly those two prefixes; `docs/APP_LINKS.md` has the `assetlinks.json` content and the device checks). `domain/link/WordLink`
parses a link (pure, table-tested; anything unexpected is `null` = open Home), `WordLinkResolver` sets the direction and looks the word up
in the local dictionary only (`search_terms`, bound parameter), and `openWordLink` in `NavGraph.kt` navigates: the word on top of Home, or
the normal search when it is not there. `WordLink.shareUrl` builds the same form for Share. Links never cause a network request.

## Learning

`StudySessionState` is an immutable value: the deck is snapshotted once, an answer is accepted only for the current
card, and completion is a state transition handled once in the ViewModel (not a callback in composition). Answers are
written through a `Mutex` in order; `review_log (session_key, entry_id)` and `study_sessions.session_key` are unique, so
duplicates are impossible even if code were to run twice. The session survives process death via `SavedStateHandle`.

## Personal collections

* **Vocabulary lists** (`word_lists`, `word_list_items`, `WordListRepository`). Names are unique ignoring case and accents
  (`name_folded`). Items point at their list (cascade on delete) but **not** at `entries`, so a list keeps a word that
  temporarily leaves the dictionary and gets it back with the entry. Lists are studied from Learn (a fixed snapshot deck,
  like every session) and travel in backups (format 2).
* **Word of the Day: the server is the only source** (`WordOfTheDayRepository`). The phone never picks a word - not from the local
  dictionary, not at random, not by hashing the date. `GET /api/word-of-the-day?date=<UTC date>` returns one word per UTC date, the
  same for everyone, already screened by the server (no offensive or distressing word); the app holds no word lists of its own, so it
  cannot drift from the server's. Usage labels are not in the sync feed or the snapshot, so the local database could not apply the
  server's rule anyway. See `BACKEND_CONTRACT.md`.
  * *Cache*: the answers of the last few days are kept in `filesDir/wotd/wotd.json`, by UTC date, each with its `ETag` and the time the
    server last confirmed it. Offline, the word the server returned for **today's UTC date** is shown; for another date, nothing.
  * *Revalidation*: a conditional request (`If-None-Match`; a `304` costs almost nothing) at app start, on every return to the foreground
    (at most one a minute), every 15 minutes while Home is shown, and in the widget's background job. A changed `id` replaces the cached
    word, the card and the widget: the server may replace a stored word it finds unsuitable.
  * *Trust*: while online, a word is trusted for an hour after the server last confirmed it; past that it is not shown until it is
    confirmed again. Offline it is shown whatever its age.
  * *Failure*: `404` (nothing suitable), `400`, `503`: no word, so no card (the cached one is dropped). Timeout, no connection, `5xx`,
    malformed body: nothing changes except that the cached word ages. Never an error card, never a crash, the rest of Home unaffected.
  * *Surfaces*: the Home card, the widget and "Previous words" (the same cache, 14 days). There is no Word-of-the-Day notification; the
    update and study-reminder notifications carry counts, never a word. The widget draws only what the phone saved and is repainted
    only when the word changed; a failed request leaves it as it is.
  * `wotd_history` is **legacy**: before this change the phone wrote its own picks there. Nothing reads it; it is emptied once at start
    (`forgetLocalPicks`) and stays only so the database schema does not change.
* **Personal-data seam** (`PersonalDataSource`: `capture` / `restore`). One self-contained, versioned snapshot of
  everything personal; the local file backup is its only implementation. Remote account sync would build on it, but the
  server contract, authentication and conflict policy do not exist, so nothing remote is implemented.

## Data usage

`DownloadCountingInterceptor` (OkHttp *network* interceptor) counts the bytes of the snapshot file and the `updates` pages as
they cross the wire (compressed, interrupted downloads count what arrived). `SyncEngine` records the difference across
each attempt in `sync_state` (`last_download_bytes`, `total_download_bytes`); Settings shows both. Attempts that
download nothing keep the previous "last" figure.

## Release, backup policy and size

* **R8** minification and resource shrinking are on for `release` (`app/proguard-rules.pro`): the release APK is about
  4 MB against about 25 MB for debug. The minified build was exercised on a device (backup export/restore, every tab).
  Archive `mapping.txt` with each release. Signing material comes from an untracked `keystore.properties`
  (see `RELEASING.md`).
* **Android backup**: cloud backup carries only the settings file (the database can exceed the 25 MB cloud quota, which
  would make Android skip the whole backup, and the dictionary is rebuildable); device-to-device transfer also carries
  the database, so a new phone starts with the same favorites, lists and progress. For everything else the user has
  "Back up my data".
* **Scale** (`SearchScaleTest`, synthetic words, desktop JVM, not a phone): at 20,000 entries a keystroke costs about
  10 ms; at 150,000 entries 3-35 ms while typing, about 150 ms for a word that does not exist (a `LIKE` scan for
  later-word matches plus typo candidates) and about 165 ms for a definition search. Exact lookup, prefix lookup and
  browsing use the term indexes (asserted via `EXPLAIN QUERY PLAN`). A synthetic 150,000-entry seed database is about
  91 MB raw and about 37 MB compressed in the APK. These are estimates: real data and on-device timings are still to
  be measured once the full dictionary exists. If later-word matching proves too slow, index later words as their own
  term rows instead of scanning.

## Database versions

| Version | Notes |
|---|---|
| 8 → 9 | adds `entries.status` (now idempotent) |
| 9 → 10 | `search_terms` (+backfill), FTS over meanings, `sync_state` (replaces `sync_metadata`), `review_log`, idempotent sessions, `recently_viewed`, `pending_suggestions`, legacy `recent_searches` folded into `search_history` |
| 11 → 12 | additive: `meanings.mara_words` (the Mara words of each sense). Also clears `sync_state.cursor`, so the next sync downloads the complete dictionary (which carries them for every sense) instead of a delta that would only bring the words changed since. |
| 10 → 11 | purely additive: `word_lists` + `word_list_items` (vocabulary lists), `wotd_history`, and two download counters on `sync_state`. Verified on a real phone upgrading from 10 with every row intact. |

Versions before 8 were never exported; such a database is recovered rather than migrated.
