# `core:backup`

> Encrypted, portable backup and restore of all Shellify app data using PBKDF2 + AES-256-GCM

## Overview

`core:backup` lets users export the entirety of their Shellify data (installed PWAs, icons, theme settings, and isolated per-app cookies) into a single password-protected `.pwab` archive. The archive is portable across devices.

- Namespace: `io.shellify.core.backup`
- Convention plugin: `shellify.android.library`

## Purpose

- Allow users to migrate to a new device without losing any app data
- Provide scheduled automatic backups (weekly / monthly) via WorkManager
- Encrypt all sensitive data (cookies, settings) before writing to external storage

## Key Classes / Files

| Class | Description |
|---|---|
| `BackupManager` | Orchestrates backup creation and restoration. Accepts a user-supplied password; derives a 256-bit key via PBKDF2; encrypts the payload with AES-256-GCM; writes the result to a `.pwab` file via Android SAF. Restore reverses the process, and first clears every local shared space so that a restored category reusing a local id does not inherit its logins. Both operations are `suspend` functions that run to the end once started, even if the caller is cancelled; `awaitIdle()` waits for them. |
| `BackupSection` | A part of the archive. The recovery saves each one on its own (`createRescueBackup`), so one unreadable part does not cost the others. |
| `RestoreMarker` | Remembers that a restore was started, so that crashes after it can be traced to the restored data. |
| `BackupCrypto` | PBKDF2-HMAC-SHA256 key derivation (100,000 iterations) + AES-256-GCM encrypt/decrypt. Intentionally separate from `core:crypto` (which is Keystore-bound and non-exportable). The salt is random for each backup and stored unencrypted at the start of the file. |
| `BackupSettings` | DataStore-backed preferences for backup schedule: `NONE` (manual only), `WEEKLY`, or `MONTHLY`. |
| `BackupScheduler` | Registers or cancels the WorkManager job. The application lets it `follow()` the settings, so no screen has to call it. There is a job only while backups are on and an interval, a folder and a readable password are set. A damaged settings file is reported, so that the next start offers to repair it. |
| `BackupWorker` | The `CoroutineWorker` that calls `BackupManager.backup()`. Gets its services by casting the application to `BackupServiceProvider`. Waits while `canBackUp` is false, because the app needs a repair. |

### `.pwab` archive format

The file is `[salt 32 bytes][nonce 12 bytes][AES-256-GCM ciphertext and tag]`. The ciphertext is a ZIP archive:

```
├── meta.json: format version, time, package name, API level
├── db/dump.sql: SQL dump of core:database
├── settings.json: theme, language, engine, ad blocker, lock and backup settings
├── icons/, icon_packs/: icon files
├── datastore/: preference files (theme, password, backup)
├── shared_prefs/: language and icon pack state
├── cookies.json: cookies of the apps, readable once the archive is decrypted
└── webview/: WebView profile folders (API 33+ only, best effort)
```

The recovery screen writes the same format without `webview/`. It leaves website data on the device by default.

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
    BM->>BM: collect database dump, icons,\nsettings, cookies, profiles into a ZIP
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
    BM->>BM: import database, icons,\nsettings, cookies, profiles
    BM-->>UI: Result.success
```

## Configuration

| Item | Value / Notes |
|---|---|
| Archive file extension | `.pwab` |
| Encryption | AES-256-GCM |
| Key derivation | PBKDF2-HMAC-SHA256, 100,000 iterations |
| Key size | 256 bits |
| Salt storage | First 32 bytes of the file, unencrypted |
| GCM nonce | Random per backup; the 12 bytes after the salt |
| Backup schedules | `NONE`, `WEEKLY`, `MONTHLY` |
| Storage access | Android Storage Access Framework (no `WRITE_EXTERNAL_STORAGE`) |
| WorkManager unique work name | `"shellify_scheduled_backup"` |

**Consumers:** `feature:settings` (backup/restore UI), `feature:onboarding` (optional backup setup step during first launch).
