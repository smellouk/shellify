# `feature:recovery`

> The screen that opens instead of Shellify when it crashes at every start.

## Overview

`RecoveryActivity` runs in its own process, `:recovery`, so that it works while the app does not. The logic is in [`core:recovery`](../../core/recovery/README.md).

## Flow

```mermaid
graph LR
    CHECKING --> RESULT
    RESULT -->|small repair| WORKING
    RESULT -->|save and repair| REVIEW
    RESULT -->|restore a file or start over| WORKING
    REVIEW -->|place, password if none is saved| WORKING
    WORKING --> DONE
    WORKING --> FAILED
```

## Key Files

| File | Purpose |
|---|---|
| `RecoveryActivity` | File picker, device lock, restart of the app |
| `RecoveryViewModel` | Steps, app lock, what is recommended |
| `RecoveryUiState` | What the screen shows |
| `RecoveryScreen`, `RecoveryDialogs`, `RecoveryDetails`, `RecoveryComponents` | The screen, built from the same parts as the settings and What's New |
| `RecoveryTexts` | Text for each cause, fix and failure |

## Rules

- The screen must open when settings, database and engines are broken: the default theme and the language of the device are used when the settings cannot be read.
- Names of apps are shown only after the app lock was opened. The technical details never contain them.
- The backup password from the settings is used without asking. The user can choose another one, and is asked when there is none or when it does not open the chosen file.
- Texts say what happened and what to do, without technical terms.
