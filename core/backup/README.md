# `core:backup`

> Encrypted, portable backup and restore of all Shellify app data using PBKDF2 + AES-256-GCM

## Overview

`core:backup` lets users export the entirety of their Shellify data (installed PWAs, icons, settings, and the cookies, sign-ins and stored data of the websites, from the System WebView and from GeckoView) into a single password-protected `.pwab` archive. The archive is portable across devices.

- Namespace: `io.shellify.core.backup`
- Convention plugin: `shellify.android.library`

## Purpose

- Allow users to migrate to a new device without losing any app data
- Provide scheduled automatic backups (weekly / monthly) via WorkManager
- Encrypt all sensitive data (cookies, settings) before writing to external storage

## Key Classes / Files

| Class | Description |
|---|---|
| `BackupManager` | Orchestrates backup creation and restoration. Accepts a user-supplied password; derives a 256-bit key via PBKDF2; encrypts the payload with AES-256-GCM; writes the result to a `.pwab` file via Android SAF. Restore reverses the process, and first clears every local shared space so that a restored category reusing a local id does not inherit its logins. It returns true when the backup has website data: the app then has to start anew, see [Website data](#website-data). Both operations are `suspend` functions that run to the end once started, even if the caller is cancelled; `awaitIdle()` waits for them. |
| `BackupSection` | A part of the archive. The recovery saves each one on its own (`createRescueBackup`), so one unreadable part does not cost the others. |
| `RestoreMarker` | Remembers that a restore was started, so that crashes after it can be traced to the restored data. |
| `BackupCrypto` | PBKDF2-HMAC-SHA256 key derivation (100,000 iterations) + AES-256-GCM encrypt/decrypt. Intentionally separate from `core:crypto` (which is Keystore-bound and non-exportable). The salt is random for each backup and stored unencrypted at the start of the file. Encrypts and decrypts as a stream, because website data can be larger than the memory. Still reads the format of older versions. |
| `BackupContent` | A backup whose password and integrity were checked. It can be opened again to read it. |
| `WebsiteDataSaver` | Copies the files of both engines while they may be in use, and puts them into the archive. |
| `WebsiteDataRestore` | Keeps restored website data in a waiting folder and swaps it in at the next start, before an engine runs. |
| `WebsiteFiles` | Knows where the engines keep their data, and which files are caches or belong to this device only. |
| `BackupSettings` | DataStore-backed preferences for backup schedule: `NONE` (manual only), `WEEKLY`, or `MONTHLY`. |
| `BackupScheduler` | Registers or cancels the WorkManager job. The application lets it `follow()` the settings, so no screen has to call it. There is a job only while backups are on and an interval, a folder and a readable password are set. A damaged settings file is reported, so that the next start offers to repair it. |
| `BackupWorker` | The `CoroutineWorker` that calls `BackupManager.backup()`. Gets its services by casting the application to `BackupServiceProvider`. Waits while `canBackUp` is false, because the app needs a repair. |

### `.pwab` archive format

The file is `[magic 8 bytes][salt 32 bytes][nonce prefix 7 bytes]`, followed by chunks of 256 KiB. Each chunk is encrypted with AES-256-GCM and has its own 16-byte tag. Its nonce is the prefix, the number of the chunk and a mark for the last one, so chunks can't be swapped, left out or cut off without notice.

Versions up to 1.4.3 wrote `[salt 32 bytes][nonce 12 bytes][ciphertext and tag]`. Such files can still be restored. Older versions can't read the new format.

The decrypted content is a ZIP archive:

```
├── meta.json: format version, time, package name, API level, whether website data is included
├── db/dump.sql: SQL dump of core:database
├── settings.json: theme, language, engine, user agent, ad blocker, lock and backup settings
├── icons/, icon_packs/: icon files
├── datastore/: preference files (theme, password, backup)
├── shared_prefs/: language and icon pack state
├── cookies.json: cookies of the apps on Android 12 and older, readable once the archive is decrypted
└── websites/
    ├── webview/: profiles of the System WebView
    └── gecko/: cookies and storage from the GeckoView profile
```

A chosen Chrome (mobile) user agent is stored as `CHROME_MOBILE_CHOSEN`. Up to 1.5.1, `CHROME_MOBILE` was the default and is in every backup of a user who chose nothing, so a restore ignores it.

The recovery screen writes the same format without `websites/`. It leaves website data on the device by default.

### Website data

The engines keep their files open and overwrite them when they like, so website data can't be replaced while the app runs. A restore puts it into a waiting folder. `ShellifyApplication` calls `WebsiteDataRestore.apply()` at the next start, before an engine loads. A folder that was not finished is thrown away, and a swap that was interrupted goes on at the start after that.

A backup without website data, such as one from an older version, leaves the website data on the device as it is.

### Secrets in the archive

| Item | In the archive? |
|---|---|
| App password | Its PBKDF2 hash, so the same password works after a restore |
| Backup password for scheduled backups | Encrypted with a key from this device's Keystore, so another device can't read it |
| Database passphrase | No. Each device creates its own |

The archive holds cookies and logins. Whoever knows the backup password can use them, so don't share the file.

## Dependencies

```kotlin
// core/backup/build.gradle.kts
dependencies {
    api(project(":core:domain"))
    implementation(project(":core:database"))
    implementation(project(":core:crypto"))
    implementation(project(":core:security"))
    implementation(project(":core:isolation"))
    implementation(project(":core:iconpack"))
    implementation(project(":core:theme"))
    implementation("com.google.code.gson:gson:<version>")
    implementation("androidx.work:work-runtime-ktx:<version>")
    implementation("androidx.documentfile:documentfile:<version>")
}
```

## Usage

**Creating a backup:**

```kotlin
// User picks a folder via SAF; the folder comes from ActivityResultContracts.OpenDocumentTree
backupManager.backup(password = "hunter2", directoryUri = pickedFolderUri)
```

**Restoring from a backup:**

```kotlin
// User picks the .pwab file via SAF
backupManager.restore(password = "hunter2", sourceUri = pickedFileUri)
```

**Scheduling automatic backups:**

```kotlin
backupSettings.setSchedule(BackupSchedule.WEEKLY)
// BackupScheduler follows the settings and registers or cancels the WorkManager job
```

**Cancelling a scheduled backup:**

```kotlin
backupSettings.setSchedule(BackupSchedule.NONE)
```

## Mermaid Diagram

```mermaid
sequenceDiagram
    actor User
    participant UI as feature:settings
    participant BM as BackupManager
    participant BC as BackupCrypto
    participant SAF as Android SAF

    User->>UI: tap "Create Backup"
    UI->>User: password prompt
    User->>UI: enters password
    UI->>BM: backup(password, directoryUri)
    BM->>BC: PBKDF2(password, randomSalt) → 256-bit key
    BM->>BM: collect database dump, icons,\nsettings, cookies, website data into a ZIP
    BM->>BC: AES-256-GCM encrypt the ZIP
    BM->>SAF: write .pwab file to the folder
    SAF-->>User: file saved ✓

    Note over User,SAF: Restore reverses the flow

    User->>UI: tap "Restore Backup"
    UI->>User: pick .pwab file + password
    UI->>BM: restore(password, sourceUri)
    BM->>SAF: read .pwab from sourceUri
    BM->>BC: PBKDF2(password, storedSalt) → key
    BM->>BC: AES-256-GCM decrypt
    BM->>BM: import database, icons,\nsettings, cookies, website data to wait
    BM-->>UI: success, with or without a restart
```

## Configuration

| Item | Value / Notes |
|---|---|
| Archive file extension | `.pwab` |
| Encryption | AES-256-GCM |
| Key derivation | PBKDF2-HMAC-SHA256, 100,000 iterations |
| Key size | 256 bits |
| Salt storage | The 32 bytes after the magic, unencrypted |
| GCM nonce | 7 random bytes per backup, the chunk number and the mark of the last chunk |
| Backup schedules | `NONE`, `WEEKLY`, `MONTHLY` |
| Storage access | Android Storage Access Framework (no `WRITE_EXTERNAL_STORAGE`) |
| WorkManager unique work name | `"shellify_scheduled_backup"` |

**Consumers:** `feature:settings` (backup/restore UI), `feature:onboarding` (optional backup setup step during first launch).
