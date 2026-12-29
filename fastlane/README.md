# fastlane

> Store listing texts and images. F-Droid and similar stores read them from this folder in the source code.

Nothing here is part of the app or of the build. The Fastlane tool itself is not used; only its folder layout is, because F-Droid supports it.

## Layout

```
metadata/android/<language>/
├── title.txt               at most 30 characters (Google Play; F-Droid allows 50)
├── short_description.txt   at most 80 characters
├── full_description.txt    at most 4000 characters
├── changelogs/<versionCode>.txt   at most 500 characters, optional
└── images/
    ├── icon.png            512 x 512, a copy of docs/icon.png
    └── phoneScreenshots/   1.png, 2.png, ... (PNG or JPEG)
```

Languages: `en-US`, `fr-FR` and `ar`. Change all three together. Images are only in `en-US`.

F-Droid's description of the layout: <https://f-droid.org/en/docs/All_About_Descriptions_Graphics_and_Screenshots/>

## Rules

- Describe only what the released app does. Stores read the texts of the released version, not of the main branch.
- No em dashes, as everywhere in this repository.
- A changelog file must be named after the exact `versionCode`. `app/build.gradle.kts` uses the number of git commits for it, so the file must be added in the release commit itself, and its name is the commit count including that commit. Any later commit or rebase before the tag makes the name wrong.

## Still missing: screenshots

There is no `phoneScreenshots` folder yet. The Roborazzi goldens in `app/src/test/snapshots/images` are too small (320 x 470) and show placeholder icons. Take 4 to 6 screenshots on a phone, in this order:

1. Home screen with a few social sites and the category filter
2. A site that is open, with the control center
3. App settings, privacy part: lock, incognito, tracker blocking
4. A category with shared sign-in turned on
5. A Tor app with its status
6. Reading mode, dark theme

## Check the lengths

```bash
python3 - <<'PY'
import pathlib
limits = {"title.txt": 30, "short_description.txt": 80, "full_description.txt": 4000}
for path in sorted(pathlib.Path("fastlane/metadata/android").glob("*/*.txt")):
    size = len(path.read_text(encoding="utf-8").strip())
    print("ok " if size <= limits[path.name] else "TOO LONG", size, path)
PY
```
