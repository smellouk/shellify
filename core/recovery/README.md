# `core:recovery`

> Gets Shellify going again when it crashes at every start.

## Overview

The module notices a crash loop, finds out what is broken and repairs it without losing the user's apps. The screen is in [`feature:recovery`](../../feature/recovery/README.md).

## How a loop is noticed

`CrashGuard` runs in the main process only, before anything else of the app.

1. Every run in which a screen was opened is noted in a small file. The run counts as crashed when the exception handler was called or, on Android 11 and later, when the system reports a native crash.
2. Three crashes in a row, each within 30 seconds of the start, are a loop (`LoopRule`). A run that lives longer or ends in another way starts the count again.
3. In a loop the app opens neither its database nor GeckoView. Whatever screen is opened first, from the launcher, a shortcut or a link, is replaced by the recovery screen, and the main process ends.
4. A damaged settings file that the app survives, such as the one for backups, is noted as well. The next start then opens the recovery screen, which says so instead of reporting a crash loop.
5. When the recovery screen itself fails to open three times, the app starts normally again.

The files are plain text in `noBackupFilesDir`. They hold class names and code locations, never messages, addresses or names of apps.

## How the cause is found

`Diagnoser` checks first and guesses last:

1. `HealthChecks`: free storage, database key, database, each settings file, GeckoView, System WebView.
2. The recorded crashes: which library or part of the app they happened in.
3. A restore that ran shortly before.

## How it is repaired

| Class | Job |
|---|---|
| `RecoveryCenter` | Everything the screen can do |
| `VerifiedBackup` | A backup that was written, read back and decrypted. The only way to get one is to do all three. |
| `SavedPassword` | The backup password from the settings, when it can still be read. It never leaves this module. |
| `Repair` | Save, clear, restore, check. Undoes everything when a step fails. |
| `DataSwap` | Moves the old data aside instead of deleting it, and writes a journal. An interrupted repair is undone at the next start. |
| `OwnData` | Which files belong to Shellify and which to the websites |
| `LockRule` | What has to be unlocked before data is shown, saved or changed |

Rules that must not be broken:

- Nothing is cleared before a `VerifiedBackup` exists, unless the user confirmed to start over.
- Website data and the GeckoView download stay, unless the user chooses otherwise. The backup that a repair makes does not contain them. A backup file from the settings has website data: restoring it here brings the sign-ins back at the next start.
- A full repair keeps the stored backup password. Restoring a file from another installation, which cannot be read here, stores the password that the user typed for it.
- The client certificate choices are forgotten by a full repair, because a backup never contains them. The certificates stay in Android and the website asks again. Removing one unreadable app keeps the choices of the others.
- The app password is asked for before data leaves the app. Without a way to check it, only restoring a file or starting over is left, and the saved backup password is not used.

## Dependencies

`core:domain`, `core:backup`, `core:crypto`, `core:engine`, `core:isolation`, `core:security`, `core:theme`. The database is reached through `DatabaseDoctor` from `core:domain`.

## Adding a settings file or a folder

Add it to `SettingsFile` or `OwnData`. Otherwise a repair leaves it as it is.
