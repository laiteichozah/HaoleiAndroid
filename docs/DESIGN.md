# Haolei design system

A dictionary should feel calm, literary and unhurried. The look is **ink and light**: a deep, softly lit backdrop,
frosted cards, and a serif for the words themselves.

| Home | Word page | Learn |
|---|---|---|
| ![Home, dark](design/home_midnight_dark.jpg) | ![Word page, dark](design/detail_midnight_dark.jpg) | ![Learn, dark](design/learn_overview_dark.jpg) |

| Home (light) | Home (Forest) | Settings |
|---|---|---|
| ![Home, light](design/home_midnight_light.jpg) | ![Home, Forest theme](design/home_forest_dark.jpg) | ![Settings](design/settings_dark.jpg) |

*(Screenshots are rendered by `DesignGalleryTest` from the real composables with the ten-word sample dictionary.)*

## Principles

1. **No flat fills.** Every screen sits on a gradient backdrop with two soft glows of the theme's colours
   (`ui/theme/Backdrop.kt`). It is drawn once per size, never animates, and costs one pass of three rectangles.
2. **Glass, not boxes.** Cards are rounded, translucent panels with a light edge and no drop shadow
   (`ui/components/Surfaces.kt`: `HaoleiCard`, tones `Glass`, `Raised`, `Accent`, `Quiet`). Depth comes from the
   backdrop glow and from tone.
3. **Words are set in a serif.** Headwords and titles use Newsreader; the interface uses Inter. Mara's accented letters
   (ô, â…) are covered by both (`ui/theme/Type.kt`).
4. **One accent per idea.** The theme's primary carries action and translation; a warm gold (shared by all themes) marks
   parts of speech, streaks and favorites; the accent hue appears sparingly in containers.
5. **Readable, provably.** Text contrast is tested, not eyeballed (see below).

## Colour

`ui/theme/Palette.kt` generates six themes - Midnight (default), Abyss, Slate, Forest, Paper, Arctic - each with a real
**light and dark** variant, from three numbers per theme (hue, accent hue, saturation) plus a depth for OLED-black
Abyss. Primary colours are searched for the lightest/darkest value that still reaches 5:1 against their surface.

The backdrop is derived from whichever `ColorScheme` is active, so Android's wallpaper colours (Settings → Dynamic
color, now **opt-in**) get the same gradient treatment as Haolei's own palettes.

`ThemeUiTest` fails the build if, for any theme in either mode:

* a text/background pair of the scheme is below 4.5:1 (WCAG AA), or
* text is below 4.5:1 on a glass card at the top, middle or bottom of the backdrop gradient, or on the bare backdrop.

## Type

| Role | Face | Where |
|---|---|---|
| display, headline, title-large | Newsreader (serif) 500-600 | headwords, screen titles, card titles |
| title-medium/small, body, label | Inter 400-700 | everything functional |

Both are SIL Open Font License 1.1 variable fonts, subset to the Latin ranges the app needs (about 700 KB for the three
files); licences are in `docs/licenses/` and in Settings → Open-source licenses.

## Components

`ui/components/`: `HaoleiCard`, `DictionaryRow` (a glass card per entry), `WotdHeroCard`, `QuoteBlock` (examples as
quotations), `TagPill`, `IconBadge`, `SectionHeader` (spaced capitals, announced as written), `EmptyState`,
`SyncStatusChip`, `HaoleiChip`, settings rows, `BrandMark` (the logo, as a circle), and the chrome: `HaoleiScaffold` + `HaoleiTopAppBar`
(transparent, so the backdrop shows) and `HaoleiNavigationBar` (a floating glass pill; the rail and drawer use the same
colours).

## Away from the main screens

* **Logo and launcher icon:** the HAOLEI wordmark logo (`res/drawable-nodpi/logo.png`, supplied by the project owner) is used unchanged as the in-app mark and, padded into the adaptive-icon safe zone, as the launcher icon on the brand gradient. A separate single-colour silhouette of the lettering is the Android 13 themed icon. The stock template icons were removed.
* **Launch:** the window background and the Android 12 splash colour match the backdrop (light and dark), so there is
  no flat flash before the first frame.
* **Widget:** a gradient background with a fine edge in light and dark, with matching text colours.

## Reviewing the design without a device

```
HAOLEI_GALLERY_DIR=C:/some/folder ./gradlew testDebugUnitTest --tests "*DesignGalleryTest"
```

renders the key screens (light and dark, several themes) to PNG files using the real composables. Without the variable
the gallery tests are skipped.
