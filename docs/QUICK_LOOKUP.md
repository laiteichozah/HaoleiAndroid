# Quick Lookup

Look up an English word (or a short phrase) in Haolei without leaving the app you are reading. Off by default; everything
runs on the phone, offline.

## The Android reality (read this first)

Since **Android 10**, an app can read the clipboard only while it has input focus (the keyboard is the one exception).
There is **no supported way** for Haolei to notice a copy while another app is in front. Apps that appear to do so use an
accessibility service, a custom keyboard or a hidden API — all of which can see far more than the clipboard. Haolei uses
none of them, and a test (`ManifestTest`) fails if one is ever added.

So Haolei does not pretend to be automatic. It looks something up **at the moment you ask**, in whichever of these ways
suits the app you are in:

| Way | What you do | Reads the clipboard? | Needs a permission? |
|---|---|---|---|
| **Selection menu** | Long-press a word → **Look up in Haolei** (`ACTION_PROCESS_TEXT`) | No – Android hands over the selected text | No |
| **Share sheet** | Share text → **Haolei: look up** (`ACTION_SEND`) | No | No |
| **Quick Settings tile** | Copy a word, pull down the shade, tap **Look up** | Once, when the Quick Lookup window gains focus | No |
| **Notification shortcut** (opt-in) | Copy, then tap the silent **Look up copied text** notification | Once, as above | Notifications (Android 13+) |
| **Launcher shortcut** | Long-press Haolei's icon → **Look up copied text** | Once, as above | No |
| **When I open Haolei** (opt-in) | Open Haolei with a word copied | Once per *new* copy, while Haolei has focus | No |

How the one-time read works: the tile, notification and shortcut open `QuickLookupActivity`, a see-through activity. When its
window gains focus (`onWindowFocusChanged`) it reads the clipboard once. If Android answers "empty" it retries once after
200 ms (focus can be registered a moment late) and then says so honestly.

Android 12+ shows its own *"Haolei pasted from your clipboard"* notice whenever an app reads a clip another app copied. That
is Android informing the user and cannot be suppressed; the settings page says so.

## Two ways to show the result

* **Card** (default, no permission): the popup is drawn by the translucent activity in front of the app. Tap outside it or press
  Back to close. You must close it to carry on in the app behind.
* **Floating popup** (opt-in; "Display over other apps" / `SYSTEM_ALERT_WINDOW`): the activity only gathers the text and hands it to
  `QuickLookupOverlayService`, which draws the same card in a `TYPE_APPLICATION_OVERLAY` window and stops itself when the card
  closes. The window is not focusable and not touch-modal, so the app underneath stays usable; the card is dragged by its header
  and closes by itself after the chosen time (any touch restarts the countdown; it never counts down while expanded).
  Tapping outside deliberately does **not** close it — scrolling the app underneath must not dismiss it.
  The permission is asked for only from the "Floating popup" page, only when the user presses its button, and is re-checked
  every time before a window is added. If it is revoked the popup silently falls back to the card.

The overlay service is a plain started service, **not** a foreground service: nothing runs in the background, it is started by an
activity that is in front, shows one card and ends.

## What is and is not looked up

`ClipboardTextProcessor` (pure Kotlin, unit-tested) cleans and filters the text before anything touches the database:

* accepted: letters of any script (Mara `Ô`, `Â` included), internal apostrophes and hyphens, up to 60 characters (configurable
  10–200) and 8 words; surrounding quotes, brackets and full stops are stripped; curly apostrophes are straightened; text is NFC;
* ignored: URLs, e-mail addresses, anything with digits, password/token-shaped strings, symbols, sentences, empty text;
* ignored before it is even read: a clip flagged `android.content.extra.IS_SENSITIVE` (password managers), a clip Haolei itself
  copied (label `Haolei lookup`), a clip that is not text, and clips over 2,000 characters.

Lookup order (`QuickLookupRepository`, all indexed equality lookups, nothing loaded into memory):

1. English headword (case, accents, hyphen/space ignored)
2. likely base forms (`walked → walk`, `children → child`) — the popup says "Showing “walk” for “walked”"
3. Mara headword (so copying a Mara word also works)
4. otherwise "No definition found", with close headwords ("Did you mean") and, for a phrase, its separate words

Only dictionary data is ever shown; nothing is invented.

## Privacy

* Copied or selected text is never uploaded, logged, written to analytics or stored — no history, no recent-lookups list.
  It exists in memory for the life of the popup.
* Recently-viewed/search history are *not* touched by a Quick Lookup; only words the user favourites or opens in Haolei are saved.
* The "when I open Haolei" check detects a new copy from the clip's **timestamp** (readable without the content and without
  Android's notice) and reads the content once per copy. The timestamp lives in memory only.
* While Quick Lookup is off, Haolei is absent from other apps' selection menus and Share sheet, has no tile, shortcut or
  notification (those manifest entries are declared disabled and switched on only by the setting), and reads nothing.

## Settings → Quick Lookup

Master switch · how-to · tile helper (Android 13+ asks for confirmation) · what happens when Haolei opens (do nothing / offer /
look up) · floating popup + permission page · notification shortcut · pronunciation · examples · auto-close (5/10/20/30 s/never) ·
position · light/dark/system/like Haolei · text size · longest text · reset. Stored in the app's single DataStore under `ql_*` keys.

## The offer at launch

Quick Lookup lives in Settings and does nothing until switched on, so most people never find it. While it is **off**, Haolei offers
it up front: a dialog "Look up words in any app" with **Turn on** / **Not now**, shown once each time Haolei is opened.

* The dialog is modal and **does not close on Back or a tap outside**: an answer is needed. "Not now" is a real answer — it changes
  no setting and stores nothing, so the question simply comes back the next time Haolei is opened (the dialog says so).
* **Turn on** does exactly what the switch in Settings does (`QuickLookupSettingsRepository.setEnabled(true)`; the coordinator then
  enables the menu, Share and tile entries). It needs no Android permission. A short "how to use it" follows, with **More options**
  (opens Settings → Quick Lookup) and **Done**. The how-to repeats the honest limit: a lookup starts when the person taps; Haolei
  never reads the clipboard on its own.
* Never shown when Quick Lookup is already on, or when Haolei was opened **by a link** (notification, widget, shortcut): that person came
  for a particular word. Once per launch means once per `MainActivity` instance: rotating, or Android restoring the activity after
  killing the process, does not ask again (the stage is in `SavedStateHandle`).
* Code: `ui/quicklookup/QuickLookupIntro.kt` (`QuickLookupIntroViewModel`, `QuickLookupIntro`, `QuickLookupIntroDialog`), drawn by
  `MainNavigation`'s `overlay` slot so "More options" can navigate. Tests: `IntroViewModelTest`, `IntroDialogUiTest`.

## Code map (`org.marareih.haolei.quicklookup`)

| File | Role |
|---|---|
| `ClipboardTextProcessor` | filter + clean (pure) |
| `EnglishForms` | base-form guesses (pure) |
| `ClipboardReader` | one-shot read, sensitive/own/non-text detection, content-free `describe()` |
| `QuickLookupRepository` | the lookup |
| `QuickLookupSession` / `…ViewModel` | popup state and behaviour, shared by both hosts |
| `QuickLookupActivity` | translucent host; reads the clipboard on focus |
| `QuickLookupOverlayService` / `…OverlayWindow` / `OverlayPlacement` | floating host, window, placement maths |
| `QuickLookupTileService`, `QuickLookupSurfaces` | tile; notification + manifest entry switching + launcher shortcut |
| `ClipboardLookupManager` | the "when I open Haolei" check |
| `ui/quicklookup/*` | card, popup host/theme, settings page, permission page, suggestion banner, the launch offer (`QuickLookupIntro`) |

## Verification (2026-11-13)

**Automated** — 560 unit tests in the project, 215 of them for Quick Lookup, 0 failures (12 design-gallery tests are skipped unless
asked for); lint 0 errors. They cover: the text filter, English base forms, popup placement (bars, cutouts, rotation, tiny
windows), settings persistence/reset/clamping, the clipboard reader on Android 10, 12, 13, 14 and 15, the lookup repository
(including 5,000-entry speed), sessions, the activity's view model (hand-off to the overlay), the "when I open Haolei" check,
the notification/tile/shortcut/menu switching, the manifest's permission list, the Compose cards and settings pages (light and
dark, 2× font on a small phone, tablet, accessibility labels).

**On a real phone (Samsung SM-A176B, Android 17)**
* With Quick Lookup off, Android's own queries list nothing from Haolei for the selection menu, the Share sheet or the tile;
  after switching it on, all three appear. The settings and permission pages render correctly.
* Copy a word in the Google app: **no popup appears by itself** (as designed - Android does not let Haolei see it).
* Then opening Haolei with "when I open Haolei → Look it up": Haolei read Google's copied word, the lookup activity handed it to
  the overlay service, a `TYPE_APPLICATION_OVERLAY` window (1014×675 px) was added and removed exactly 10 s later (the
  auto-close time). Confirmed from the system log; no crash. This is the one-time clipboard read working on Android 17.

**Not verified by me**
* The popup's pixels on that run (the owner watched the phone; no screenshot was taken), dragging, rotation, expand/collapse and the
  speak/favourite/copy buttons on a device.
* The Quick Settings tile *click*, the notification shortcut on a device, and the selection-menu entry inside a third-party app
  (the Google search box showed no selection toolbar that could be inspected).
* Android 16 (Robolectric 4.14 stops at Android 15) and Android 8-9 devices (covered by lint's API check, not run).
