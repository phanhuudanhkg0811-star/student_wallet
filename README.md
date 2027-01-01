# StudentWallet — Personal Finance & Group Expense Sharing (Android Native)

> **CSC13009 – Mobile Application Development**  
> Faculty of Information Technology, University of Science, VNU-HCM (`FIT@HCMUS`)  
> **Group 07 — FriendForever**

**StudentWallet** is an **offline-first (local-first)** personal finance and group expense-sharing Android application tailored for university students. Built **100% natively with Kotlin, Jetpack Compose, and Material Design 3** (no cross-platform frameworks), it helps students track daily spending quickly, scan receipts and payment QR codes, manage budgets, and split shared living/travel expenses without linking bank accounts or risking cloud privacy leaks.

---

## Team Members

| ID | Student ID | Full Name |
| :-: | :--- | :--- |
| 001 | `24120280` | Phan Huu Danh |
| 002 | `24120244` | Phan Van Viet |
| 003 | `24120248` | Phi Hoang Duc |
| 004 | `24120271` | Nguyen Trung Chinh |
| 005 | `24120224` | Nguyen Anh Thai |

---

## Core User Flows & Feature Modules

The project targets **30 feature slots** across five functional domains (see [docs/FEATURES.md](docs/FEATURES.md) for the complete breakdown; features **06 and 08** are still marked `[TBD]`, while slot **14** is implemented as `:feature:assistant`):

1. **Transactions & Entry (`:feature:transaction`)**
   - Multiple wallets, internal transfers with optional fees, reversal history and balance reconciliation (F02).
   - Custom financial numeric keypad (`+`, `-`, `×`, `÷`, haptic feedback, VND formatting, range validation `0 < amount <= 999M`).
   - Recurring income and expenses with custom intervals, reminders, pause, skip and end dates via WorkManager.
   - Full-text search powered by an in-memory Room `FTS4` index with keyword highlighting and multi-dimensional filters (`< 16ms` is a device-measured target, not a hard guarantee).
   - Bulk bank statement import from `.csv` and `.xlsx` with saved mappings, debit and credit columns, transfer and duplicate checks, and batch undo.
   - Monthly trends, custom period comparisons, and month-end balance projections. The ledger also supports templates, saved filters, and bulk category edits.
2. **Computer Vision & Receipt Scanning (`:feature:scanner`)**
   - Automatic receipt capture with `CameraX` + Laplacian variance sharpness detection.
   - On-device receipt OCR using Google `ML Kit Text Recognition v2`, verification assistant, and WebP storage.
   - `VietQR` & `MoMo` EMVCo QR code reader via `ML Kit Barcode Scanning`.
   - Local high-resolution receipt image library (zoom, `90°` rotation, storage cleanup) with `Coil`.
3. **AI Personal Finance Assistant (`:feature:assistant`)**
   - Vietnamese text/voice chat for recording expenses, querying the ledger, and planning budgets.
   - On-device rule parsing for common phrases; optional Gemini via Firebase AI Logic for ambiguous sentences (the app still computes all figures locally from Room and requires confirmation before any write).
4. **Budgets, Goals & Analytics (`:feature:budget`)**
   - Multi-period budget setup with Daily Safe-to-Spend calculation, per-category limit editing/removal with 5-second Undo, and tiered overspending alerts (`80%`, `90%`, `100%`).
   - Drag-and-drop budget reallocation tool and Saving Piggy Bank goals with `Lottie` celebrations.
   - Interactive spending charts (Donut, Stacked Bar, Trend Line via Compose `Canvas`).
   - Optional bank-notification listener (only user-selected apps; local inbox requires confirmation before writing).
5. **Group Expense Splitting & Debt Settlement (`:feature:group`)**
   - Room `N-N` group/member management (`GroupEntity`, `MemberEntity`, `GroupMemberCrossRef`).
   - 4-mode splitting toolkit: equal, percentage, fixed amount, and by item (validated to `0 VND` difference).
   - Greedy **Min-Cash Flow** debt optimization reducing settlement transfers from $O(N^2)$ to at most $N - 1$.
   - One-tap personal VietQR debt payment, group cash-flow timeline with safe revert, and multi-section settlement report export (`PDF` with KPI cards & charts, `.xlsx`, `CSV`).
   - Optional **Linked Online Groups** mode (`server/`): invite code/QR linking, hybrid Online/Offline members, Google OIDC + Email auth, 2-way VietQR receipt proof verification, FCM remote push, and optional Gmail receipt (offline-first Room mode remains the default).
6. **Security, Backup & Settings (`:feature:security`)**
   - `BiometricPrompt` + 6-digit PIN hashed with `PBKDF2` and an Android Keystore AES-256-GCM key, with `30s` background auto-lock.
   - Full database and receipt image backup/restore to AES-256-GCM encrypted `.wallet` archives (v2 streaming format, with legacy v1 CBC read-only restore compatibility) protected with `PBKDF2` and verified with `SHA-256` checksums.
   - Home screen `Glance AppWidget` (`2x2`, `4x1`, `4x2`) with translucent Quick Add dialog, plus the Financial Discipline Audit Journal (`0–100` score and GitHub-style heatmap).
   - 10-language switcher (`VI`, `EN`, `JA`, `KO`, `ZH-CN`, `TH`, `FR`, `DE`, `ES`, `PT`), multi-currency (`VND`, `USD`, `EUR`), Dark/Light theme via `DataStore`, and multi-format personal report exports (`PDF`, `.xlsx`, `CSV`).

---

## Architecture & Tech Stack

### Software Architecture
- **Pattern:** Clean Architecture + Pragmatic MVI (Unidirectional Data Flow: `Intent -> ViewModel -> Domain/Data -> State/Effect`).
- **Modularization:** 8-module Gradle layout isolating shared infrastructure (`:core`), the application shell (`:app`), and six feature modules (`:feature:transaction`, `:feature:scanner`, `:feature:assistant`, `:feature:budget`, `:feature:group`, `:feature:security`) so the five developers can work in parallel with minimal merge conflicts.

### Technology Stack

| Layer / Capability | Technologies (Configured & Planned) |
| :--- | :--- |
| **Language & UI** | 100% Kotlin (`2.2.10`), Jetpack Compose (`BOM 2026.02.01`), Material Design 3, `Lottie Compose`, `Coil` |
| **Build Toolchain** | Android Gradle Plugin `9.4.1` (Built-in Kotlin), Gradle `9.6.0`, JDK `25` Daemon Toolchain, Version Catalog (`libs.versions.toml`) |
| **Android SDK Targets** | `minSdk = 26`, `compileSdk = 37`, `targetSdk = 37`, Java `11` bytecode compatibility |
| **Local Persistence** | Room Persistence Library (`AppDatabase` v7, `1-N` / `N-N` relations; in-memory `FTS4` search index in `:feature:transaction`) + Preferences `DataStore` |
| **Background & Widgets** | `WorkManager` (`PeriodicWorkRequest`), `androidx.glance` AppWidget |
| **Computer Vision** | `CameraX`, Google `ML Kit Text Recognition v2` (On-device OCR), `ML Kit Barcode Scanning` |
| **AI Assistant** | On-device rule parser + optional Gemini via Firebase AI Logic (`:feature:assistant`) |
| **Charting & Export** | Compose `Canvas` charts, Android `Canvas` multi-section PDF Generator, CSV / Excel (`.xlsx`) exporters |
| **Localization (i18n)** | 10 display languages (`AppLanguage` + `AppLocaleManager` + `values-{de,en,es,fr,ja,ko,pt,th,zh-rCN}/`) |
| **Optional Group Sync** | Self-hosted Node.js 24 (24.12.0 or newer) + Express 5 + `node:sqlite` (`server/`), Google OIDC, FCM remote push |
| **Security** | `androidx.biometric`, `Android Keystore`, `PBKDF2`, `AES-256-GCM` (v2 backup, legacy v1 CBC read-only restore), `SHA-256` integrity checks |
| **CI/CD** | GitHub Actions (`testDebugUnitTest`, `lintDebug`, `assembleDebug`, `:app:assembleRelease`, `server-ci`, `f22-ci`) |

---

## Repository Structure

> **Android Studio Tip:** Switch the Project tool window dropdown from **Android** to **Project** view to browse `docs/`, `.github/`, and module-level `README.md` files directly.

```text
student_wallet/
├── .github/
│   └── workflows/
│       └── ci.yml                  # GitHub Actions CI: Android tests/lint/debug/release + server + f22
├── backend/
│   └── f22/                        # Cloudflare Worker + D1 SePay reconciliation backend (F22)
├── docs/
│   ├── README.md                   # Documentation index
│   ├── FEATURES.md                 # 30-slot feature catalog (06, 08 TBD)
│   ├── TEAM_ALLOCATION.md          # Per-member feature allocation
│   ├── assistant-manual-test.md    # Feature 14 manual test guide
│   ├── scanner-manual-test.md      # Scanner manual test guide
│   ├── f22-setup.md                # F22 payment reconciliation setup guide
│   ├── adr/                        # Architecture Decision Records (001–004+)
│   └── privacy-policy.html         # Privacy policy (VI/EN)
├── app/                            # Application entry point & root 5-tab navigation shell
├── core/                           # Single shared module across all features
│   └── src/main/java/com/example/student_wallet/core/
│       ├── data/                   # Room DB v7, DAOs, repositories, DataStore, export writers
│       ├── domain/                 # Shared domain models, repository interfaces, QR/export logic
│       └── ui/                     # Material 3 theme, colors, typography & shared UI
├── feature/                        # 6 isolated feature modules
│   ├── transaction/                # Member 2: Entries, Keypad, FTS4 Search, Recurring, Import, Trends
│   ├── scanner/                    # Member 3: CameraX OCR, Review Assistant, VietQR, Gallery
│   ├── assistant/                  # Member 3: AI finance assistant (feature 14)
│   ├── budget/                     # Member 4: Budgets, Alerts, Piggy Bank, Charts, Bank listener
│   ├── group/                      # Member 5: Groups N-N, 4-Mode Split, Min-Cash Flow, Export, Optional Sync
│   └── security/                   # Member 1: Biometric/PIN, Backup, Settings/i18n, Widget, Audit Journal
├── server/                         # Optional Linked Group Sync backend (Node.js 24.12+, Express 5, node:sqlite)
├── CONTRIBUTING.md                 # Git branching, Conventional Commits & PR workflow rules
├── README.md                       # Project documentation
├── build.gradle.kts                # Root Gradle build configuration
└── settings.gradle.kts             # Module declarations (:app, :core, :feature:*)
```

---

## Getting Started

### Prerequisites
- **Android Studio** supporting AGP `9.4.1` and Gradle `9.6.0`
- **JDK 25** (configured via `gradle/gradle-daemon-jvm.properties` for the Gradle Daemon)
- **Android SDK Platform 37**

### Useful Commands

```bash
# Run JVM unit tests across all modules
./gradlew testDebugUnitTest

# Build the debug APK (output: app/build/outputs/apk/debug/app-debug.apk)
./gradlew assembleDebug

# Run unit tests and build the debug APK (subset of Android CI)
./gradlew testDebugUnitTest assembleDebug
```

---

## CI/CD Pipeline

Every push or pull request targeting `main` or `dev` triggers four checks in [ci.yml](.github/workflows/ci.yml). Target `dev` for contributor pull requests.

1. **Locale Parity, Unit Tests & Lint** (`android-test-and-lint`): From the repository root, run `node scripts/check-locale-parity.mjs` on Node.js 22 and `./gradlew testDebugUnitTest lintDebug --no-daemon` on Temurin JDK 25.
2. **Debug & Unsigned Release R8 Build** (`android-build`): From the repository root on Temurin JDK 25, run `./gradlew assembleDebug :app:assembleRelease --no-daemon`. This job uploads `app/build/outputs/apk/debug/app-debug.apk` as `student-wallet-debug-apk` for 7 days.
3. **Linked Group Server (Typecheck, Build & Test)** (`server-ci`): From `server/` on Node.js 24 (24.12.0 or newer), run `npm ci --engine-strict && npm run typecheck && npm run build && npm test`.
4. **F22 Payment Backend (Typecheck & Test)** (`f22-ci`): From `backend/f22/` on Node.js 24, run `npm ci && npm run typecheck && npm test`.

---

## Contributing

Please read [CONTRIBUTING.md](CONTRIBUTING.md) before writing code. All team members must work on dedicated `feat/...` branches, follow **Conventional Commits**, and pass CI checks before merging into `dev` (stable releases move from `dev` to `main`).
