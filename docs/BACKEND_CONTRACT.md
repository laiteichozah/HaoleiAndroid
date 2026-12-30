# Haolei and the dictionary API

How the Android app uses the backend. The authority is the backend repository's **`API.md`** (API version 1, frozen: it only
ever gains optional fields; a breaking change would ship as `/api/v2`). Everything below was checked against the live
server on 2026-11-13 by `LiveApiTest` (see [Verification](#verification)).

> History: earlier versions of this file described an `/api/v1/bootstrap` API that never existed in the real backend, so the
> app's sync could not work. That was replaced by this integration; the old prompts to the backend developer
> ([`BACKEND_UPDATE_PROMPT.md`](BACKEND_UPDATE_PROMPT.md), [`BACKEND_FEATURES_PROMPT.md`](BACKEND_FEATURES_PROMPT.md)) were
> answered by the backend and are kept for the record.

| Item | Value |
|---|---|
| Base URL | `https://example.invalid/` (build setting `API_BASE_URL` in `app/build.gradle.kts`; HTTPS only) |
| Format | JSON; errors `{"error", "code"?, "fields"?}` |
| Client rules | ignore unknown fields, headers and error codes (the shared `Json` does); never send `X-Install-Id` to a read endpoint |

## What the app calls

| Call | When | Code |
|---|---|---|
| `GET /api/version` | before every incremental update: `data_updated_at` not newer than our cursor → **nothing is downloaded** | `RetrofitDictionaryRemote.serverVersion`, `SyncEngine.delta` |
| `GET /api/snapshot` + `GET /api/snapshot/snapshot-vN.json.gz` | first sync, "Full refresh", or after `410 resync_required` | `fetchSnapshot`, `SnapshotReader` |
| `GET /api/updates?since=…&limit=200&include=meanings&include_removed=1` then `&cursor=…` | incremental updates | `fetchUpdates`, `ApiMapping` |
| `POST /api/app/suggestions` (header `X-Install-Id`) | the "Suggest improvement" form, with an offline queue | `submitSuggestion`, `SuggestionRepository` |
| `GET /api/credits` + `GET /api/credits/images/{id}?v=n` | the About screen's Credits / Contributors / Partners: at app start, in the background sync job and when About opens; at most once in 15 minutes; **no** `X-Install-Id`, no cookies | `fetchCredits`, `CreditsRepository`, `OkHttpCreditImageSource` |
| `GET /api/word-of-the-day?date=<UTC date>` (+ `If-None-Match`) | the Home card, the widget and "Previous words": at app start, on each return to the foreground, every 15 minutes while Home is shown, and in the widget's background job; **no** `X-Install-Id`, no cookies | `fetchWordOfTheDay`, `WordOfTheDayRepository` |
| `GET /api/health` | not used by the app (monitoring only) | `health` |

### Word of the Day

`GET /api/word-of-the-day?date=YYYY-MM-DD` returns `{ date, id, english_word, mara_word, part_of_speech, definition, example_sentence, updated_at, meanings[] }`.
The server picks one word per **UTC** date, the same for every client, and **never returns an offensive or distressing word** (usage
labels such as offensive/derogatory/vulgar, profanity, slurs, sexual terms, very distressing subjects). Usage labels are not in
`/api/updates` or the snapshot, so the app cannot repeat that screening from its own database and does not try: **the app never picks
a Word of the Day itself** (`NoLocalWordOfTheDayTest` keeps it that way).

* The request names the device's UTC date. An answer whose `date` is another date, or that has no usable `id`/word, is rejected
  (`ApiMapping.wordOfTheDay`): a proxy replaying yesterday's word must never become today's.
* `ETag` is kept with the word and sent back as `If-None-Match`; `304` keeps the word and renews its confirmation. The OkHttp client has no
  HTTP cache, so this is done by hand.
* `404 no_entries` (nothing approved, or nothing suitable), `400` (`date_out_of_range`: the phone's clock is more than a day off) and
  `503 migration_required`: the server has no word for that date, so the card is empty and the saved word is dropped. They are never shown
  as errors. A timeout, no connection, another `5xx` or an unreadable body leave the saved word alone (it ages; see ARCHITECTURE.md).
* The word for a date can legitimately change within that date (the server replaces a stored word it later finds unsuitable), which is why
  an online phone does not trust a saved word for more than about an hour without asking again.

### Credits (About screen)

`GET /api/credits` → `{ "updated_at", "credits": [...], "contributors": [...], "partners": [...] }`, each person
`{ id, name, role | null, links: [{label, url}], image_url | null }`. The developer dashboard manages the list; `updated_at` is its
change clock, so **the same value means the same list**.

* The app keeps the last list (`filesDir/credits/credits.json`) and its pictures (`credits/images/<sha-256 of the address>`), so the
  About screen is complete offline. It is replaced only when `updated_at` differs; a failed request, or an answer with none of the
  three groups (an error body, say), changes nothing. A list with nobody in it removes the old names and pictures.
* `ApiMapping.credits` tidies the text (NFC), drops people without a name, keeps **only https links without a login** (at most 6) and
  **only pictures from the API's own host under `/api/credits/images/`** over https. Anything else the server sends is data, not an
  instruction.
* A picture's address carries its version (`?v=n`), so a new picture is a new file: it is downloaded once, and the old file is deleted.
  Pictures are PNG, JPEG or WebP, at most 1.5 MB here (the server keeps them to 1 MB / 512 px); a failed picture shows the person's
  first letter and is tried again at the next refresh.

### Snapshot (first install, full refresh)

`/api/snapshot` describes the latest complete file (`version`, `data_updated_at`, `entries`, `bytes`, `sha256`, `url`). The app:

1. refuses a `url` that is not on the API's own host (an address the server sends is data, not an instruction);
2. downloads the raw `.gz` (streamed, never held whole) and reads it with `android.util.JsonReader` one entry at a time;
3. computes the SHA-256 of the **compressed bytes** while reading and compares it with the advertised value - a mismatch rejects
   the whole file, nothing from it is applied;
4. treats a file whose entry count differs from the advertised one as *incomplete*, so it can never delete local words;
5. applies it in one transaction as a **complete snapshot** (entries absent from it are removed; the writer's mass-deletion
   guard still applies).

If the server has no snapshot yet (`404 snapshot_not_ready`, `503 snapshot_unavailable`) the same result is assembled from
`/api/updates` since 1970, exactly as API.md documents. The snapshot file is several gzip members concatenated; `GZIPInputStream`
reads that as one stream.

### Incremental updates

* The cursor is the **server's** change clock: `data_updated_at` from the first page of the last run (or the newest row's
  `updated_at`), never the phone's clock. `since` is inclusive, so rows stamped exactly at the cursor come back (harmless:
  applying is idempotent) and nothing can fall between two syncs. It is stored in `sync_state` in the same transaction as the data.
* Paging is **keyset** (`cursor` = the previous `next_cursor`), stable while the dictionary is being edited, with an exact
  `hasMore`. Pages are capped at 5,000 and a repeated cursor is an error, so a misbehaving server cannot loop the app.
* `removed` (first page only) lists words that stopped being public; they are deleted locally. It is a superset (it may include a
  word we never had) - deleting a missing row is harmless.
* **`410 resync_required`** (too much changed, or the server was rebuilt): the app downloads a fresh snapshot instead.
* Rows from `/api/updates` carry the headwords, senses and examples but **not** pronunciation, etymology, grammar, notes or
  alternative spellings. For a word already stored, the writer keeps those columns (`EntryPayload.partial`) instead of blanking
  them, and counts the word as "stale" so the next full download (at most weekly, only if something changed) refreshes them.

### Mapping (`data/remote/ApiMapping.kt`)

| API | Stored as |
|---|---|
| `id` (concept id) | `entries.id` - the same id `/api/word`, `/api/search` and the snapshot use |
| `english_word`, `mara_word` | as sent, NFC (Mara `â`, `ô` are never folded); `mara_word` may be `""` |
| `part_of_speech` | `entries.part_of_speech` |
| `meanings[]` (`id`, `definition`, `examples[]`) | `meanings` rows; examples as a JSON array text; the sense's part of speech is shown as a label only when the entry has several senses |
| `meanings[].synonyms/antonyms` (entry-level, repeated on every sense) | **once**, on the entry, so the word page shows each list once |
| `meanings[].translations` (the Mara words of THAT sense, preferred first; `[]` when none; snapshot format 3 and `/api/updates?include=meanings`) | `meanings.mara_words` as a JSON array text (schema 12). A word with several senses can have a different Mara word for each ("past": pai haw / hlâno / eikha nota / hnôhlâ) while `mara_word` only holds the headline; the word page prints them under each definition. A server that does not send the field leaves them empty |
| `pronunciation.ipa`, `etymology`, `grammar`, `notes`, `alternative_spellings` | snapshot only (see above) |
| `categories` | not stored yet (no topics screen) |

### Suggestions and the install token

* `POST /api/app/suggestions` needs no account and no Turnstile. The form's words become `english_word` / `mara_word`; the
  word being improved is `source_word` / `source_lang` (`en` when there is an English word, else `mrh`); the meaning is
  `suggested_definition`. Server limits: words 120 characters, definition 5,000, example 1,000 - the form enforces 120 / 2,000 / 1,000.
* **`X-Install-Id`**: a random 32-character token (192 random bits, base64url) made once per installation (`InstallId`) and kept
  in `noBackupFilesDir`, so it is **not** in Android's cloud backup or a device transfer. It is sent only to `/api/app/*`. The
  server stores a hash; it is not an account and identifies nobody.
* Refusals: `400 validation_failed` is permanent (nothing queued, the server's `fields` are shown to the user); `429` and `5xx`
  are retried later by the queue.
* Not used yet: `GET /api/app/suggestions/{id}` (status read-back, needs a local column for the server id) and
  `POST /api/app/feedback` (Settings still opens the user's mail app).

## Data usage

`DownloadCountingInterceptor` counts the bytes of the snapshot file and the `/api/updates` pages as sent over the wire; the
small status calls are not counted. Settings shows the last and the total.

## Content

The server currently publishes **10 words** (`/api/version`: `approved_entries`). The APK's bundled dictionary is built from that
published snapshot (`tools/build_seed_db.py snapshot.json.gz --sha256 … --complete`, see the script) so a fresh offline install
shows the same 10 words with their current senses, and a first online sync that finds nothing new downloads nothing.

## Data ownership

| Data | Owner | Direction |
|---|---|---|
| Dictionary (entries, meanings) | the server | server → device only |
| Favorites, lists, history, recently viewed, study progress | the user, on the device | never overwritten by a dictionary update |
| Suggestions | the user until the server confirms | device → server, queued offline |
| Preferences | the device | local only (portable via the backup file) |

Two-way sync of personal data needs an identity and a conflict policy; the backend has none (the API.md's install token is not
one), so none is faked in the app.

## Verification

* Unit tests (Robolectric + MockWebServer) cover every call above with the real published snapshot as a fixture: checksum
  failure, foreign host, truncated / non-gzip / non-JSON files, multi-member gzip, 5,000-entry speed, paging by cursor,
  `410`, `400` with `fields`, `429`, HTML error pages, loop guards, the version probe, partial rows keeping details, removals.
* `LiveApiTest` is an opt-in check against the real server (read-only; it never posts a suggestion):
  `HAOLEI_LIVE_API=1 ./gradlew :app:testDebugUnitTest --tests "*LiveApiTest*"`. On 2026-11-13 it confirmed: version and snapshot
  agree (10 words, 0 skipped, checksum OK); the full `/api/updates` feed holds the same words and senses as the snapshot; a fresh
  database syncs 10 entries from the snapshot, and a second sync is a no-download "up to date".
* Not verified: a real `POST /api/app/suggestions` (it would put a test item in the maintainers' moderation inbox), `410
  resync_required` and `include_removed` against a server that actually produces them (mocked only; the live feed returned a
  `removed` list of 38 ids, which the app handles).
