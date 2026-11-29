// Port of Tracking.kt and Schedule.kt: the log, vials, reminders, calendar and forecasts.

import {
  EPSILON,
  FREQUENCY_OPTIONS,
  addDays,
  frequencyFor,
  occurrenceAt,
  parsePositive,
  presetLogRequest,
  type FrequencyOption,
  type SavedCycleDto,
} from './dose'

// ────────────────────────────────────────────────
// Models
// ────────────────────────────────────────────────

export interface VialDraw {
  vialId: string
  volumeMl: number
}

export interface InjectionEntry {
  id: string
  takenAtMillis: number
  compound: string
  doseAmount: string
  doseUnit: string
  site: string
  vialId?: string | null
  volumeMl?: number | null
  reminderId?: string | null
  stackDraws?: VialDraw[]
}

export interface VialRecord {
  id: string
  name: string
  totalMl: number
  remainingMl: number
  mixedAtMillis: number
  discardAtMillis?: number | null
  plannedDrawMl?: number | null
  plannedFrequencyLabel?: string | null
}

export interface ReminderRecord {
  id: string
  label: string
  frequencyLabel: string
  startMillis: number
  enabled: boolean
  doseAmount: string
  doseUnit: string
  cycleWeeks?: number | null
  presetName?: string | null
  /** Days after the first dose in each repeating week. Empty means evenly spaced doses. */
  weekOffsets: number[]
}

/** The injection being added or edited. */
export interface LogDraft {
  compound: string
  doseAmount: string
  doseUnit: string
  volumeInput: string
  takenAtMillis: number
  site: string | null
  vialId: string | null
  reminderId: string | null
  editingId: string | null
  stackDraws: VialDraw[]
}

/** The Add Vial form's starting values, so a calculator can prefill it. */
export interface VialDraft {
  name: string
  totalMlInput: string
  drawMlInput: string
  frequencyLabel: string
}

export const INJECTION_SITES = [
  'Left glute', 'Right glute',
  'Left delt', 'Right delt',
  'Left quad', 'Right quad',
  'Left abdomen', 'Right abdomen',
]

export const DOSE_UNITS = ['mg', 'mcg']

export const newId = (): string =>
  typeof crypto !== 'undefined' && 'randomUUID' in crypto
    ? crypto.randomUUID()
    : `${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}`

// ────────────────────────────────────────────────
// Vial and date helpers
// ────────────────────────────────────────────────

/** One entry per vial used: a stack draws from several, anything else from at most one. */
export function draws(entry: InjectionEntry): VialDraw[] {
  if (entry.stackDraws && entry.stackDraws.length) return entry.stackDraws
  if (entry.vialId != null && entry.volumeMl != null) return [{ vialId: entry.vialId, volumeMl: entry.volumeMl }]
  return []
}

/** An old vial can share a name with its replacement, so prefer the newest with some left. */
export function matchVial(vials: VialRecord[], name: string): VialRecord | null {
  const target = name.trim().toLowerCase()
  const named = vials.filter((v) => v.name.toLowerCase() === target)
  const withSome = named.filter((v) => v.remainingMl > 0)
  return withSome[withSome.length - 1] ?? named[named.length - 1] ?? null
}

export const afterDraw = (v: VialRecord, ml: number): VialRecord => ({
  ...v,
  remainingMl: Math.max(0, v.remainingMl - ml),
})

export const afterRestore = (v: VialRecord, ml: number): VialRecord => ({
  ...v,
  remainingMl: Math.min(v.totalMl, v.remainingMl + ml),
})

export const isPastDiscard = (v: VialRecord, now: number): boolean =>
  v.discardAtMillis != null && now >= v.discardAtMillis

export function startOfDay(millis: number): number {
  const d = new Date(millis)
  d.setHours(0, 0, 0, 0)
  return d.getTime()
}

export function withTime(dayMillis: number, hour: number, minute: number): number {
  const d = new Date(dayMillis)
  d.setHours(hour, minute, 0, 0)
  return d.getTime()
}

/** Keeps the time of day from timeMillis while moving it onto the day of dayMillis. */
export function withDate(timeMillis: number, dayMillis: number): number {
  const t = new Date(timeMillis)
  return withTime(dayMillis, t.getHours(), t.getMinutes())
}

/** One list per week of month (0-based), with nulls for the days outside it. firstDayOfWeek is 0=Sun. */
export function monthWeeks(year: number, month: number, firstDayOfWeek: number): (number | null)[][] {
  const first = new Date(year, month, 1)
  const leadingBlanks = (first.getDay() - firstDayOfWeek + 7) % 7
  const daysInMonth = new Date(year, month + 1, 0).getDate()
  const days: (number | null)[] = [
    ...Array<null>(leadingBlanks).fill(null),
    ...Array.from({ length: daysInMonth }, (_, i) => i + 1),
  ]
  const weeks: (number | null)[][] = []
  for (let i = 0; i < days.length; i += 7) {
    const week = days.slice(i, i + 7)
    while (week.length < 7) week.push(null)
    weeks.push(week)
  }
  return weeks
}

// ────────────────────────────────────────────────
// Scheduled doses
// ────────────────────────────────────────────────

export type DoseStatus = 'TAKEN' | 'DUE' | 'MISSED' | 'UPCOMING'
export const DOSE_STATUSES: DoseStatus[] = ['TAKEN', 'DUE', 'MISSED', 'UPCOMING']

export interface ScheduledDose {
  reminderId: string
  label: string
  atMillis: number
  status: DoseStatus
}

export interface CycleProgress {
  taken: number
  missed: number
  total: number
}

export interface CycleStart {
  startMillis: number
  weekOffsets: number[]
}

export interface VialForecast {
  dosesLeft: number
  weeksLeft: number | null
  runOutMillis: number | null
  isLow: boolean
  discardComesFirst: boolean
}

const LOW_STOCK_DOSES = 2
const LOW_STOCK_DAYS = 7
const FORECAST_DRAWS = 5

export const reminderFrequency = (r: ReminderRecord): FrequencyOption | undefined =>
  frequencyFor(r.frequencyLabel)

/** Null when the schedule has no end date. */
export function totalDoses(r: ReminderRecord): number | null {
  if (r.cycleWeeks == null) return null
  const f = reminderFrequency(r)
  if (!f) return null
  return Math.floor(r.cycleWeeks * f.pinsPerWeek + EPSILON)
}

/** Brings a linked reminder in line with its preset. A preset with no schedule leaves it unchanged. */
export function syncedWith(r: ReminderRecord, preset: SavedCycleDto): ReminderRecord {
  const frequency = FREQUENCY_OPTIONS.find((f) => f.label === preset.frequencyLabel)
  if (!frequency) return r
  const dose = presetLogRequest(preset, frequency)
  const weeks = parsePositive(preset.lengthWeeks)
  return {
    ...r,
    label: preset.cycleName,
    frequencyLabel: frequency.label,
    cycleWeeks: weeks.ok ? weeks.value : null,
    doseAmount: dose?.doseAmount ?? r.doseAmount,
    doseUnit: dose?.doseUnit ?? r.doseUnit,
    presetName: preset.cycleName,
    weekOffsets: r.weekOffsets.length === frequency.pinsPerWeek ? r.weekOffsets : [],
  }
}

export function sameReminder(a: ReminderRecord, b: ReminderRecord): boolean {
  return JSON.stringify(a) === JSON.stringify(b)
}

/** How many fixed weekdays a schedule can use. Other schedules drift across the week. */
export function fixedWeekdayCount(frequency: FrequencyOption): number {
  if (frequency.pinsPerWeek === 1) return 1
  if (frequency.pinsPerWeek === 2) return 2
  return 0
}

/** Three days on, as evenly as a week allows: Monday pairs with Thursday. Weekdays are 0=Sun..6=Sat. */
export const pairedWeekday = (firstWeekday: number): number => (firstWeekday + 3) % 7

/** A time already gone today moves to tomorrow, so a new schedule never starts with a missed dose. */
export function firstReminderTime(dayMillis: number, hour: number, minute: number, now: number): number {
  const chosen = withTime(dayMillis, hour, minute)
  const isEarlierToday = chosen <= now && startOfDay(chosen) === startOfDay(now)
  return isEarlierToday ? addDays(chosen, 1) : chosen
}

/**
 * The first chosen weekday on or after the start day, plus the gaps to the others. A time already
 * gone today is skipped, so the first dose still lands on a day the user chose.
 */
export function cycleStart(
  dayMillis: number,
  hour: number,
  minute: number,
  weekdays: number[],
  now: number,
): CycleStart {
  const earliest = firstReminderTime(dayMillis, hour, minute, now)
  if (weekdays.length === 0) return { startMillis: earliest, weekOffsets: [] }
  const earliestWeekday = new Date(earliest).getDay()
  const daysAway = [...new Set(weekdays.map((w) => (w - earliestWeekday + 7) % 7))].sort((a, b) => a - b)
  return {
    startMillis: addDays(earliest, daysAway[0]),
    weekOffsets: daysAway.map((d) => d - daysAway[0]),
  }
}

export const entryMatches = (entry: InjectionEntry, r: ReminderRecord): boolean =>
  entry.reminderId === r.id || entry.compound.toLowerCase() === r.label.toLowerCase()

/**
 * A dose counts as taken if it was logged any time between its own day and the next scheduled
 * day, so a late dose isn't reported as missed. Only once that window closes is it missed.
 */
export function scheduledDoses(
  r: ReminderRecord,
  entries: InjectionEntry[],
  rangeStart: number,
  rangeEnd: number,
  now: number,
): ScheduledDose[] {
  const f = reminderFrequency(r)
  if (!f) return []
  const limit = totalDoses(r)
  const takenTimes = entries.filter((e) => entryMatches(e, r)).map((e) => e.takenAtMillis)
  const doses: ScheduledDose[] = []
  // Skip straight to just before the range rather than walking every past dose.
  let index = 0
  if (Number.isFinite(rangeStart) && rangeStart > r.startMillis) {
    index = Math.max(0, Math.floor(((rangeStart - r.startMillis) / 86_400_000) * (f.pinsPerWeek / 7)) - 2)
  }
  while (limit === null || index < limit) {
    const at = occurrenceAt(r.startMillis, f.pinsPerWeek, index, r.weekOffsets)
    if (at >= rangeEnd) break
    if (at >= rangeStart) {
      const windowStart = startOfDay(at)
      const windowEnd = startOfDay(occurrenceAt(r.startMillis, f.pinsPerWeek, index + 1, r.weekOffsets))
      let status: DoseStatus
      if (takenTimes.some((t) => t >= windowStart && t < windowEnd)) status = 'TAKEN'
      else if (now >= windowEnd) status = 'MISSED'
      else if (now >= windowStart) status = 'DUE'
      else status = 'UPCOMING'
      doses.push({ reminderId: r.id, label: r.label, atMillis: at, status })
    }
    index++
    if (limit === null && !Number.isFinite(rangeEnd)) break
  }
  return doses
}

/** Null when the schedule has no end date, because there's nothing to measure against. */
export function cycleProgress(r: ReminderRecord, entries: InjectionEntry[], now: number): CycleProgress | null {
  const total = totalDoses(r)
  if (total === null) return null
  const doses = scheduledDoses(r, entries, -Infinity, Infinity, now)
  return {
    taken: doses.filter((d) => d.status === 'TAKEN').length,
    missed: doses.filter((d) => d.status === 'MISSED').length,
    total,
  }
}

// ────────────────────────────────────────────────
// Vial forecast
// ────────────────────────────────────────────────

export function reminderForVial(
  vial: VialRecord,
  reminders: ReminderRecord[],
  entries: InjectionEntry[],
): ReminderRecord | null {
  const active = reminders.filter((r) => r.enabled)
  const byName = active.find((r) => r.label.toLowerCase() === vial.name.toLowerCase())
  if (byName) return byName
  const entry = entries.find((e) => e.reminderId != null && draws(e).some((d) => d.vialId === vial.id))
  return entry ? (active.find((r) => r.id === entry.reminderId) ?? null) : null
}

/**
 * Logged draws and active reminders show what's really happening, so they take priority. Until
 * those exist, the planned draw and schedule from when the vial was added are used. With no draw
 * size at all there's no forecast, and with no schedule there's no duration or date.
 */
export function forecastVial(
  vial: VialRecord,
  reminders: ReminderRecord[],
  entries: InjectionEntry[],
  now: number,
): VialForecast | null {
  const recent = entries
    .flatMap(draws)
    .filter((d) => d.vialId === vial.id)
    .map((d) => d.volumeMl)
    .slice(0, FORECAST_DRAWS)
  const drawMl = recent.length ? recent.reduce((a, b) => a + b, 0) / recent.length : vial.plannedDrawMl
  if (drawMl == null || drawMl <= 0) return null

  const dosesLeft = Math.floor(vial.remainingMl / drawMl + EPSILON)
  const linked = reminderForVial(vial, reminders, entries)
  const pinsPerWeek =
    (linked ? reminderFrequency(linked)?.pinsPerWeek : undefined) ??
    frequencyFor(vial.plannedFrequencyLabel)?.pinsPerWeek ??
    null
  const daysLeft = pinsPerWeek != null ? Math.ceil((dosesLeft * 7) / pinsPerWeek) : null
  const runOutMillis = daysLeft != null ? addDays(now, daysLeft) : null
  return {
    dosesLeft,
    weeksLeft: pinsPerWeek != null ? dosesLeft / pinsPerWeek : null,
    runOutMillis,
    isLow: dosesLeft <= LOW_STOCK_DOSES || (daysLeft != null && daysLeft <= LOW_STOCK_DAYS),
    discardComesFirst:
      runOutMillis != null && vial.discardAtMillis != null && vial.discardAtMillis < runOutMillis,
  }
}
