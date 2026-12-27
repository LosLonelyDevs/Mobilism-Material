# App themes

Appearance has 13 built-in themes: Catppuccin Latte/Frappé, Rosé Pine Dawn/Rosé Pine, Solarized Light/Dark, Atom One Light/Dark, Tokyo Day/Night, Alucard/Dracula, and AMOLED Black. One picker has collapsible Light and Dark sections, sorted alphabetically. The current theme's section opens by default. Each option shows its palette below the name.

AMOLED Black uses pure black backgrounds and base surfaces, with dark gray raised surfaces and readable accents. Tonal elevation does not tint its black surfaces. Select it under Dark; existing theme choices stay unchanged.

Tokyo Night and Geist are the defaults. Wallpaper colors do not override the selected palette. Font names preview their own typeface. Bundled fonts are open source; [licenses ship in the APK](font-licenses.md). System sans serif is also available.

Use custom font stays last in the font menu. It accepts TTF, OTF, and TTC files up to 10 MiB, validates them, and saves a private local copy. Invalid files leave the current font unchanged.

`ThemeDefinition` holds identity, display name, light/dark mode, and a complete Material `ColorScheme`. Screens use that scheme through `MaterialTheme`; palette constants belong only in theme definitions. Typography and motion are separate preferences.

## Theme definitions

Turn on **Custom themes** in **Developer options**. It starts off. Open **Settings > Appearance > Theme** and choose **Add custom theme** at the end of the list.

### Open VSX and Visual Studio Marketplace

Tap [Open VSX](https://open-vsx.org/search?q=theme) or [Marketplace](https://marketplace.visualstudio.com/search?target=VSCode&category=Themes) to browse themes in your browser. Copy the extension page URL, return to the app, tap **Paste**, then **Load theme**.

Marketplace links download directly from Microsoft. If an Open VSX listing returns HTTP 404, the app tries the same publisher, extension and version on Visual Studio Marketplace. Other failures stay with the original registry. The app reads the color palettes and the extension’s bundled raster logo without executing extension code. Saved themes keep a local logo thumbnail.

For local imports, tap **Choose JSON or VSIX file**. Select a VS Code color theme, a JSON object of workbench colors, or a VSIX package. If the package contains several themes, select one from **Color theme**. Check the preview, give it a unique name, and tap **Save and apply**. Turning off the experiment keeps saved themes available.

**Download example template** saves Tokyo Night as VS Code JSON. Edit the colors and rename it before saving. A minimal palette looks like this.

```json
{
  "name": "Deep Sea",
  "type": "dark",
  "colors": {
    "editor.background": "#0D1B26",
    "editor.foreground": "#DAEBF6",
    "button.background": "#8CD5FA",
    "textLink.foreground": "#98E6CB"
  }
}
```

The app maps editor, sidebar, button, link and terminal colors to Material roles. It derives missing colors and adjusts contrast. Syntax highlighting and icon themes do not affect the app. Package imports resolve local JSON includes. Standalone files need their own workbench colors.

Limits are 2 MiB per JSON file, 12 MiB per VSIX, 24 MiB expanded, 2,048 entries and 64 themes per package.

### Mobilism version 1 compatibility

The app still reads existing Mobilism JSON files and stores converted palettes in this format.

[Frappé Custom](themes/frappe-custom.json) is another example.

- `schemaVersion`: integer `1`.
- `id`: 2–64 lowercase letters, digits, or hyphens, beginning with a letter or digit. Built-in IDs cannot be overwritten.
- `name`: 1–60 characters after trimming. Names must be unique across built-in and saved themes, ignoring case and extra spaces.
- `dark`: boolean controlling light/dark system-bar appearance.
- `colors`: all Material roles in the example, each an opaque `#RRGGBB` value. Missing or malformed Material roles reject the import.
- Optional `colors.originalPoster` sets the original poster accent.
- Optional `colors.success` and `colors.onSuccess` style supported-host buttons. Frappé uses green `#A6D189` on `#232634`. Older version 1 themes without these roles fall back to their tertiary pair.
- Optional `reading`/`onReading`, `featured`/`onFeatured`, and `personalization`/`onPersonalization` pairs style Books and architecture controls, popularity and preferred hosts, and appearance controls respectively. They fall back to tertiary, secondary, and primary pairs for older themes. Frappé uses peach, yellow, and pink.

Heading colors follow hierarchy through one `AppHeading` component: page titles use primary blue, section headings secondary mauve, and subheadings reading peach. The same level uses the same color on every screen. Feature accents apply to icons, buttons, badges, and surfaces: Apps blue, Games mauve, Books peach, replies and refresh teal, popularity yellow, appearance pink, and saved/supported states green. Tinted containers derive from semantic colors; screens never hardcode palette values. Labels and icons remain present so color is not the only cue.

Mobilism version 1 files are limited to 64 KiB. Imported documents are stored atomically in private app storage. Reusing a custom ID assigns a fresh ID to the new theme. Existing themes stay intact. An unreadable theme falls back to the built-in theme. Selection, font, and reduced motion persist across launches.

Role pairs such as `primary`/`onPrimary` and `surface`/`onSurface` must remain readable. Schema validation checks structure, not perceptual contrast; theme authors must check contrast, disabled/error states, and content at enlarged font scales before distributing themes.

## Extending the system

Add bundled definitions to `ThemeCatalog.builtIn`, or import custom definitions without editing feature screens. Keep role names and version 1 behavior stable. If the contract changes, add explicit schema migration rather than silently changing existing documents. Future theme packs can add previews and metadata around this contract.

The startup window uses Frappé until saved appearance state loads. Runtime colors, navigation bars, and all Compose screens then follow the selected theme. The native release-text bridge explicitly receives the same text/link colors and font.
