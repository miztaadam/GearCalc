# GearCalc

A dose and cycle calculator for Android and the web, by AppsbyAdam.

GearCalc works out injection volumes and syringe markings for oil-based compounds, reconstituted peptides and blends. It also keeps a dose log, tracks vials, and reminds you when the next dose is due.

**Web app:** https://gear-calc-rho.vercel.app
**Android:** download the APK from the [latest release](../../releases/latest)

> **Not medical advice.** GearCalc is a calculator. It does not recommend doses, and it can't check that a compound, dose or schedule is safe for you. Always double-check the numbers yourself, and talk to a qualified medical professional before using any medication.

## Features

- **Calculators** for oil stacks, peptides (with bacteriostatic water) and blends, showing the result as units and mL on your chosen syringe
- **Syringe reading** with warnings when a dose is over capacity, below the smallest mark, or between printed marks
- **Dose log** with a calendar, plus an HGH kit tracker
- **Vial tracking** with a forecast of when each vial runs out
- **Reminders** for upcoming doses
- **Backup and restore** in one file format that works on both Android and the web
- **App lock** (Android) and a home-screen widget

Your data stays on your device. There's no account and no server.

## Project layout

| Folder | What it is |
| --- | --- |
| `app/` | Android app (Kotlin, Jetpack Compose, Room) |
| `smoketest/` | UiAutomator smoke test that runs against the R8-optimised build |
| `web/` | Web app (React, TypeScript, Vite). See [web/README.md](web/README.md) |
| `fixtures/` | Sample backup file used by the tests |

## Building

### Android

Requires JDK 17 or newer and the Android SDK.

```bash
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleDebug       # debug APK
```

Release builds are signed with a keystore that isn't in this repo. To sign your own, create a `keystore.properties` file in the project root:

```properties
storeFile=path/to/your.jks
passwordFile=path/to/password.txt
keyAlias=your-alias
```

### Web

```bash
cd web
npm install
npm run dev     # local dev server
npm test        # unit tests
npm run build   # static site in dist/
```

## Licence

[MIT](LICENSE)
