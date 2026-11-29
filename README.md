# Kica

Kica is a Fluent-style, cross-platform PicACG client built with Kotlin and
Compose Multiplatform. It shares its UI, navigation, domain models, state
management, and SQLite persistence between Android and desktop while keeping
networking and platform integrations in focused modules.

The application ID, Android namespace, Gradle group, and root Kotlin package are
all `top.ntutn.kica`.

> [!IMPORTANT]
> Kica is an unofficial client created for technical research and personal use.
> It is not affiliated with, endorsed by, or operated by PicACG. Users are
> responsible for complying with applicable law, service terms, and content
> restrictions. No account, content, or service availability is provided by
> this project.

## Features

- Login with secure token storage; passwords are never persisted
- Recommendations, random comics, categories, rankings, search, and favorites
- Comic details, episodes, favorite and like actions
- Complete, interactive tags with keyword search, copying, and persistent local blocking
- Optional picky mode: Settings → 挑剔模式; only list comics matching any allowed tag
  (whole-tag, case-insensitive matching). Unknown tags stay hidden until verified;
  an empty allowlist hides all comics, and category/tag blocks still take priority.
- History and per-episode reading progress
- Vertical, paged left-to-right, paged right-to-left, and desktop double-page
  reading modes with zoom
- Persistent chapter downloads with retry, pause, resume, cancellation, and
  offline files
- Responsive navigation:
  - bottom navigation on phones
  - navigation rail on tablets
  - Fluent-style left navigation on desktop
- Light and dark Fluent themes
- Direct, system, HTTP, and SOCKS5 proxy modes in the networking core
- Android background downloads through WorkManager and desktop download resume

The first release intentionally excludes registration, password recovery,
comments, chat, games, NAS/WebDAV/SMB, local comic libraries, format conversion,
and image enhancement.

## Project layout

| Module | Responsibility |
| --- | --- |
| `shared` | Compose UI, navigation, models, repositories, download state, and SQLDelight database |
| `networkJvm` | Retrofit/OkHttp service, request signing, DTO mapping, proxy support, and file downloads |
| `androidApp` | Android entry point, Keystore credentials, WorkManager, notifications, and Android storage |
| `desktopApp` | Compose Desktop entry point, OS credential integration, downloads, and native packaging |

## Requirements

- JDK 21 (the Gradle daemon toolchain)
- Android Studio or Android SDK command-line tools
- Android SDK Platform 37 and Build Tools compatible with AGP 9.5.0
- Windows x64 or Linux x64 for first-tier desktop builds

The shared desktop sources remain compatible with macOS, but macOS packaging is
not part of the supported release or CI matrix.

Compose Multiplatform uses plugin and core library version `1.12.2`. Fluent UI
uses the Android/JVM fork
[`zerofancy/compose-fluent-ui`](https://github.com/zerofancy/compose-fluent-ui)
at the fixed JitPack version `0.2.0-dev-20261114.1` (commit
`f32667f97c026c0abc65f6e6bc25b492f28b1966`). Its repository is scoped to the
`com.github.zerofancy.compose-fluent-ui` group in `settings.gradle.kts`.

## Build

Use the checked-in Gradle 9.8.1 wrapper:

```bash
./gradlew build
```

On Windows PowerShell:

```powershell
.\gradlew.bat build
```

If the Android SDK is not discovered automatically, create an untracked
`local.properties` file:

```properties
sdk.dir=C\:\\path\\to\\Android\\Sdk
```

## Run

Run the desktop application:

```bash
./gradlew :desktopApp:run
```

Install the Android debug build on a connected device:

```bash
./gradlew :androidApp:installDebug
```

## Logging

The desktop application uses SLF4J with Logback and writes INFO-level logs to
the console. HTTP request summaries and API errors are logged by the networking
module. Email usernames, passwords, tokens, API keys, authorization headers,
signatures, cookies, and proxy authorization values are redacted.

## Test

Run JVM and multiplatform unit tests:

```bash
./gradlew :shared:desktopTest :networkJvm:test :androidApp:testDebugUnitTest
```

Run Android lint:

```bash
./gradlew :androidApp:lintDebug
```

Verify database migrations:

```bash
./gradlew :shared:verifyCommonMainKicaDatabaseMigration
```

Versioned schema baselines are stored as reviewable SQL under
`shared/databases`. Gradle generates the SQLite files
needed for verification under `shared/build/generated/migration-baselines`.
Generated `.db` files are build outputs and must not be committed.

Real-service tests are not enabled by default and must never embed credentials.

## Package

Create a Windows EXE on Windows:

```powershell
.\gradlew.bat :desktopApp:packageExe
```

For an optimized release installer, use `:desktopApp:packageReleaseExe`.
The EXE under `desktopApp/build/compose/binaries/main-release/exe` is an
installer. To run without installation, use `:desktopApp:createReleaseDistributable`
and launch `main-release/app/Kica/Kica.exe`, keeping its `app` and `runtime`
directories alongside it.

Increment `nativeDistributions.packageVersion` in `desktopApp/build.gradle.kts`
when distributing an update, and retain the Windows `upgradeUuid`. Rebuilding
an already installed version can fail with Windows Installer error 1638.

Create a Debian package on Linux:

```bash
./gradlew :desktopApp:packageDeb
```

Android Release signing uses the system keyring by default. Configure your
existing keystore and initialize its passwords as described in the
[keyring signing guide](docs/keyring-signing.html), then build signed artifacts:

```bash
./gradlew :androidApp:verifyReleaseSigning :androidApp:assembleRelease :androidApp:bundleRelease
```

Signing passwords must not enter Gradle's configuration cache, so it is disabled
by default. Before configuring credentials, use `-PkeyringSigning=false` for
Debug builds, desktop builds, tests, or IDE sync. Explicitly disabling signing
also makes Release artifacts unsigned; missing credentials otherwise fail the build.

## Security

- Passwords are used only for the login request and are not saved.
- Tokens use Android Keystore on Android and an OS credential service on
  desktop. When no desktop credential service is available, the session remains
  process-local.
- Logs and surfaced protocol errors redact email usernames, API keys,
  authorization, passwords, tokens, cookies, proxy authorization, and
  signature values.
- Accounts, test credentials, proxy credentials, signing keys, certificates,
  and `local.properties` must not be committed.

## Upstream and license

Kica is licensed under the GNU Lesser General Public License v3.0. See
[`LICENSE`](LICENSE), [`UPSTREAM.md`](UPSTREAM.md), and
[`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
