# GearCalc for the web

A browser version of the GearCalc Android app (Dosage & Cycle Manager). It has the same calculators, log, calendar, reminders and vial tracker, and it reads and writes the same backup file format.

## What's here

| Area | Android source | Web source |
| --- | --- | --- |
| Dose maths (oil stack, peptide, blend, syringe marks) | `DoseCalculator.kt` | `src/logic/dose.ts` |
| Log, vials, reminders, calendar, vial forecast | `Tracking.kt`, `Schedule.kt` | `src/logic/tracking.ts` |
| Saved data and backup | `StorageHelper`, `TrackingStore`, `Backup.kt` | `src/logic/storage.ts` (localStorage) |
| ViewModels | `MainActivity.kt`, `TrackerScreens.kt` | `src/state.ts` |
| Screens | `*Screens.kt`, `CalendarScreen.kt`, `SharedUi.kt` | `src/screens/`, `src/ui.tsx` |

The Kotlin unit tests (plus web dosing-safety, backup-hardening and forecast edge-case tests) live in `src/logic/*.test.ts` (114 tests).

## Commands

```bash
npm install
npm run dev           # local dev server
npm test              # unit tests (run in Europe/London so the DST test is real)
npm run build         # static site in dist/ — deploy anywhere (Vercel, Netlify, GitHub Pages)
npm run build:single  # one self-contained HTML file in dist-single/
```

## Differences from the Android app

- **Storage**: data lives in the browser's localStorage for that site. Use Export/Import Backup to move it; backups work in both directions with the Android app.
- **Reminders**: a browser tab can't wake itself like an Android alarm, so reminder notifications only appear while the page is open.
- **App lock**: not included. Biometric lock has no simple web equivalent, and localStorage isn't encrypted anyway.
- **Vial discard date**: the Add Vial form has an optional "discard after (days)" field. The Android model stores a discard date but has no field to set it.
