// localStorage version of StorageHelper / TrackingStore / BackupManager.
// Keys and JSON shapes match the Android app, so a backup file moves between the two.

import type {
  BlendPeptideDto,
  CompoundDataDto,
  SavedBlendDto,
  SavedCycleDto,
  SavedPeptideDto,
} from './dose'
import type { InjectionEntry, ReminderRecord, VialDraw, VialRecord } from './tracking'

const PREFIX = 'gearcalc:'

export const KEYS = {
  activeStack: 'active_compound_stack',
  stackSettings: 'stack_settings',
  activePeptide: 'active_peptide',
  activeBlend: 'active_blend',
  savedCycles: 'saved_cycles_list',
  savedBlends: 'saved_blend_presets_v2',
  savedPeptides: 'saved_peptide_presets',
  log: 'injection_log',
  vials: 'tracked_vials',
  reminders: 'injection_reminders',
  darkMode: 'is_dark_mode',
} as const

export const BACKUP_KEYS: string[] = [
  KEYS.activeStack,
  KEYS.stackSettings,
  KEYS.activePeptide,
  KEYS.activeBlend,
  KEYS.savedCycles,
  KEYS.savedBlends,
  KEYS.savedPeptides,
  KEYS.log,
  KEYS.vials,
  KEYS.reminders,
]

// ────────────────────────────────────────────────
// Raw access
// ────────────────────────────────────────────────

export function getRaw(key: string): string | null {
  try {
    return localStorage.getItem(PREFIX + key)
  } catch {
    return null
  }
}

/** Returns false when the browser refuses to store (private mode, quota). */
export function setRaw(key: string, value: string | null): boolean {
  try {
    if (value === null) localStorage.removeItem(PREFIX + key)
    else localStorage.setItem(PREFIX + key, value)
    return true
  } catch {
    return false
  }
}

const parse = (raw: string | null): unknown => {
  if (raw == null || raw.trim() === '') return undefined
  try {
    return JSON.parse(raw)
  } catch {
    return null // present but unreadable
  }
}

// ────────────────────────────────────────────────
// Field readers that mimic org.json's get/opt
// ────────────────────────────────────────────────

type Obj = Record<string, unknown>
class ReadError extends Error {}

const isObj = (v: unknown): v is Obj => typeof v === 'object' && v !== null && !Array.isArray(v)
const obj = (v: unknown): Obj => {
  if (!isObj(v)) throw new ReadError()
  return v
}
const str = (o: Obj, k: string): string => {
  const v = o[k]
  if (typeof v === 'string') return v
  if (typeof v === 'number' || typeof v === 'boolean') return String(v)
  throw new ReadError()
}
const optStr = (o: Obj, k: string, fallback: string): string => {
  const v = o[k]
  return v == null ? fallback : typeof v === 'string' ? v : String(v)
}
const num = (o: Obj, k: string): number => {
  const raw = o[k]
  if (typeof raw === 'string' && raw.trim() === '') throw new ReadError()
  const v = typeof raw === 'string' ? Number(raw) : raw
  if (typeof v !== 'number' || !Number.isFinite(v)) throw new ReadError()
  return v
}
const optNum = (o: Obj, k: string): number | null => (k in o && o[k] != null ? num(o, k) : null)
const arr = (o: Obj, k: string): unknown[] => {
  const v = o[k]
  if (!Array.isArray(v)) throw new ReadError()
  return v
}

/** Items that parsed, plus a count of the ones that didn't, so callers can report them. */
export interface Loaded<T> {
  items: T[]
  skipped: number
}

function parseList<T>(raw: string | null, read: (o: Obj) => T): Loaded<T> {
  const data = parse(raw)
  if (data === undefined) return { items: [], skipped: 0 }
  if (!Array.isArray(data)) return { items: [], skipped: 1 }
  const items: T[] = []
  let skipped = 0
  for (const item of data) {
    try {
      items.push(read(obj(item)))
    } catch {
      skipped++
    }
  }
  return { items, skipped }
}

// ────────────────────────────────────────────────
// Converters
// ────────────────────────────────────────────────

const compoundFrom = (o: Obj): CompoundDataDto => ({
  name: str(o, 'name'),
  conc: str(o, 'conc'),
  dose: str(o, 'dose'),
  vialMl: str(o, 'vialMl'),
})

export const cycleFrom = (o: Obj): SavedCycleDto => ({
  cycleName: str(o, 'cycleName'),
  syringeLabel: optStr(o, 'syringeLabel', ''),
  frequencyLabel: optStr(o, 'frequencyLabel', ''),
  lengthWeeks: optStr(o, 'lengthWeeks', ''),
  compounds: arr(o, 'compounds').map((c) => compoundFrom(obj(c))),
})

export const blendFrom = (o: Obj): SavedBlendDto => ({
  presetName: str(o, 'presetName'),
  bacWater: optStr(o, 'bacWater', '2.0'),
  targetDose: optStr(o, 'targetDose', '250'),
  primaryIndex: typeof o.primaryIndex === 'number' && Number.isInteger(o.primaryIndex) ? o.primaryIndex : 0,
  frequencyLabel: optStr(o, 'frequencyLabel', ''),
  syringeLabel: optStr(o, 'syringeLabel', ''),
  peptides: arr(o, 'peptides').map((p): BlendPeptideDto => {
    const po = obj(p)
    return { name: str(po, 'name'), mg: str(po, 'mg') }
  }),
})

export const peptideFrom = (presetName: string, o: Obj): SavedPeptideDto => ({
  presetName,
  name: str(o, 'name'),
  vial: str(o, 'vial'),
  bac: str(o, 'bac'),
  dose: str(o, 'dose'),
  syringeLabel: optStr(o, 'syringeLabel', ''),
  frequencyLabel: optStr(o, 'frequencyLabel', ''),
})

const peptideTo = (p: SavedPeptideDto) => ({
  name: p.name,
  vial: p.vial,
  bac: p.bac,
  dose: p.dose,
  syringeLabel: p.syringeLabel,
  frequencyLabel: p.frequencyLabel,
})

export const injectionFrom = (o: Obj): InjectionEntry => ({
  id: str(o, 'id'),
  takenAtMillis: num(o, 'takenAt'),
  compound: str(o, 'compound'),
  doseAmount: str(o, 'doseAmount'),
  doseUnit: str(o, 'doseUnit'),
  site: optStr(o, 'site', ''),
  vialId: o.vialId != null ? str(o, 'vialId') : null,
  volumeMl: optNum(o, 'volumeMl'),
  reminderId: o.reminderId != null ? str(o, 'reminderId') : null,
  stackDraws: Array.isArray(o.stackDraws)
    ? o.stackDraws.map((d): VialDraw => {
        const dO = obj(d)
        return { vialId: str(dO, 'vialId'), volumeMl: num(dO, 'volumeMl') }
      })
    : [],
})

export const injectionTo = (e: InjectionEntry): Obj => {
  const o: Obj = {
    id: e.id,
    takenAt: e.takenAtMillis,
    compound: e.compound,
    doseAmount: e.doseAmount,
    doseUnit: e.doseUnit,
    site: e.site,
  }
  if (e.vialId != null) o.vialId = e.vialId
  if (e.volumeMl != null) o.volumeMl = e.volumeMl
  if (e.reminderId != null) o.reminderId = e.reminderId
  if (e.stackDraws && e.stackDraws.length) o.stackDraws = e.stackDraws
  return o
}

export const vialFrom = (o: Obj): VialRecord => ({
  id: str(o, 'id'),
  name: str(o, 'name'),
  totalMl: num(o, 'totalMl'),
  remainingMl: num(o, 'remainingMl'),
  mixedAtMillis: num(o, 'mixedAt'),
  discardAtMillis: optNum(o, 'discardAt'),
  plannedDrawMl: optNum(o, 'plannedDrawMl'),
  plannedFrequencyLabel: o.plannedFrequencyLabel != null ? str(o, 'plannedFrequencyLabel') : null,
})

export const vialTo = (v: VialRecord): Obj => {
  const o: Obj = {
    id: v.id,
    name: v.name,
    totalMl: v.totalMl,
    remainingMl: v.remainingMl,
    mixedAt: v.mixedAtMillis,
  }
  if (v.discardAtMillis != null) o.discardAt = v.discardAtMillis
  if (v.plannedDrawMl != null) o.plannedDrawMl = v.plannedDrawMl
  if (v.plannedFrequencyLabel != null) o.plannedFrequencyLabel = v.plannedFrequencyLabel
  return o
}

export const reminderFrom = (o: Obj): ReminderRecord => ({
  id: str(o, 'id'),
  label: str(o, 'label'),
  frequencyLabel: str(o, 'frequencyLabel'),
  startMillis: num(o, 'startMillis'),
  enabled: typeof o.enabled === 'boolean' ? o.enabled : true,
  doseAmount: optStr(o, 'doseAmount', ''),
  doseUnit: optStr(o, 'doseUnit', 'mg'),
  cycleWeeks: optNum(o, 'cycleWeeks'),
  presetName: o.presetName != null ? str(o, 'presetName') : null,
  weekOffsets: Array.isArray(o.weekOffsets) ? o.weekOffsets.map(Number).filter(Number.isFinite) : [],
})

export const reminderTo = (r: ReminderRecord): Obj => {
  const o: Obj = {
    id: r.id,
    label: r.label,
    frequencyLabel: r.frequencyLabel,
    startMillis: r.startMillis,
    enabled: r.enabled,
    doseAmount: r.doseAmount,
    doseUnit: r.doseUnit,
  }
  if (r.cycleWeeks != null) o.cycleWeeks = r.cycleWeeks
  if (r.presetName != null) o.presetName = r.presetName
  if (r.weekOffsets.length) o.weekOffsets = r.weekOffsets
  return o
}

// ────────────────────────────────────────────────
// Typed load / save
// ────────────────────────────────────────────────

function loadListKey<T>(key: string, read: (o: Obj) => T): Loaded<T> {
  const raw = getRaw(key)
  const loaded = parseList(raw, read)
  // Lists are rewritten whole, so set aside anything unreadable before the next save drops it.
  if (loaded.skipped > 0) setRaw(`${key}_unreadable`, raw)
  return loaded
}

const saveJson = (key: string, value: unknown): boolean => setRaw(key, JSON.stringify(value))

export const loadLog = () => loadListKey(KEYS.log, injectionFrom)
export const loadVials = () => loadListKey(KEYS.vials, vialFrom)
export const loadReminders = () => loadListKey(KEYS.reminders, reminderFrom)
export const saveLog = (items: InjectionEntry[]) => saveJson(KEYS.log, items.map(injectionTo))
export const saveVials = (items: VialRecord[]) => saveJson(KEYS.vials, items.map(vialTo))
export const saveReminders = (items: ReminderRecord[]) => saveJson(KEYS.reminders, items.map(reminderTo))

export const loadCycles = () => loadListKey(KEYS.savedCycles, cycleFrom)
export const saveCycles = (items: SavedCycleDto[]) => saveJson(KEYS.savedCycles, items)
export const loadBlends = () => loadListKey(KEYS.savedBlends, blendFrom)
export const saveBlends = (items: SavedBlendDto[]) => saveJson(KEYS.savedBlends, items)

/** Peptide presets are an object keyed by preset name, as on Android. */
export function loadPeptides(): Loaded<SavedPeptideDto> {
  const raw = getRaw(KEYS.savedPeptides)
  const data = parse(raw)
  if (data === undefined) return { items: [], skipped: 0 }
  if (!isObj(data)) {
    setRaw(`${KEYS.savedPeptides}_unreadable`, raw)
    return { items: [], skipped: 1 }
  }
  const items: SavedPeptideDto[] = []
  let skipped = 0
  for (const [key, value] of Object.entries(data)) {
    try {
      items.push(peptideFrom(key, obj(value)))
    } catch {
      skipped++
    }
  }
  if (skipped > 0) setRaw(`${KEYS.savedPeptides}_unreadable`, raw)
  return { items, skipped }
}

export const savePeptides = (items: SavedPeptideDto[]) =>
  saveJson(KEYS.savedPeptides, Object.fromEntries(items.map((p) => [p.presetName, peptideTo(p)])))

export function loadActiveStack(): CompoundDataDto[] | null {
  const data = parse(getRaw(KEYS.activeStack))
  if (!Array.isArray(data)) return null
  const items = data.filter(isObj).map((o) => ({
    name: optStr(o, 'name', ''),
    conc: optStr(o, 'conc', '250'),
    dose: optStr(o, 'dose', '300'),
    vialMl: optStr(o, 'vialMl', '10'),
  }))
  return items.length ? items : null
}
export const saveActiveStack = (items: CompoundDataDto[]) => saveJson(KEYS.activeStack, items)

export interface StackSettings {
  syringeLabel: string
  frequencyLabel: string
  lengthWeeks: string
}
export function loadStackSettings(): StackSettings | null {
  const data = parse(getRaw(KEYS.stackSettings))
  if (!isObj(data)) return null
  try {
    return {
      syringeLabel: str(data, 'syringeLabel'),
      frequencyLabel: str(data, 'frequencyLabel'),
      lengthWeeks: str(data, 'lengthWeeks'),
    }
  } catch {
    return null
  }
}
export const saveStackSettings = (s: StackSettings) => saveJson(KEYS.stackSettings, s)

export function loadActivePeptide(): SavedPeptideDto | null {
  const data = parse(getRaw(KEYS.activePeptide))
  if (!isObj(data)) return null
  try {
    return peptideFrom('', data)
  } catch {
    return null
  }
}
export const saveActivePeptide = (p: SavedPeptideDto) => saveJson(KEYS.activePeptide, peptideTo(p))

export function loadActiveBlend(): SavedBlendDto | null {
  const data = parse(getRaw(KEYS.activeBlend))
  if (!isObj(data)) return null
  try {
    return blendFrom({ presetName: '', ...data })
  } catch {
    return null
  }
}
export const saveActiveBlend = (b: SavedBlendDto) => saveJson(KEYS.activeBlend, b)

export function loadDarkMode(): boolean | null {
  const raw = getRaw(KEYS.darkMode)
  return raw === null ? null : raw === 'true'
}
export const saveDarkMode = (dark: boolean) => setRaw(KEYS.darkMode, String(dark))

// ────────────────────────────────────────────────
// Presets: replace by name ignoring case, delete first exact match
// ────────────────────────────────────────────────

export function upsertByName<T>(items: T[], name: (t: T) => string, item: T): T[] {
  const target = name(item).toLowerCase()
  const out: T[] = []
  let placed = false
  for (const current of items) {
    if (name(current).toLowerCase() === target) {
      if (!placed) {
        out.push(item)
        placed = true
      }
    } else out.push(current)
  }
  if (!placed) out.push(item)
  return out
}

/** Removes only the first match, so an older duplicate name can't take a second preset with it. */
export function removeFirstByName<T>(items: T[], name: (t: T) => string, target: string): [T[], T | null] {
  const idx = items.findIndex((t) => name(t) === target)
  if (idx < 0) return [items, null]
  return [[...items.slice(0, idx), ...items.slice(idx + 1)], items[idx]]
}

// ────────────────────────────────────────────────
// Backup
// ────────────────────────────────────────────────

const BACKUP_FORMAT = 1
const MAX_BACKUP_CHARS = 5_000_000

const ARRAY_BACKUP_KEYS = new Set<string>([
  KEYS.activeStack,
  KEYS.savedCycles,
  KEYS.savedBlends,
  KEYS.log,
  KEYS.vials,
  KEYS.reminders,
])

export type BackupRead = { ok: true; values: Record<string, string> } | { ok: false; message: string }

export interface BackupSummary {
  exportedAt: number | null
  presets: number
  logEntries: number
  vials: number
  reminders: number
}

export function currentValues(): Record<string, string> {
  const out: Record<string, string> = {}
  for (const key of BACKUP_KEYS) {
    const raw = getRaw(key)
    if (raw !== null) out[key] = raw
  }
  return out
}

export function buildBackup(values: Record<string, string>, exportedAtMillis: number): string {
  return JSON.stringify({ format: BACKUP_FORMAT, exportedAt: exportedAtMillis, data: values }, null, 2)
}

export function parseBackupExportedAt(text: string): number | null {
  try {
    const root = JSON.parse(text)
    if (isObj(root) && typeof root.exportedAt === 'number' && Number.isFinite(root.exportedAt)) {
      return root.exportedAt
    }
  } catch {
    /* ignore */
  }
  return null
}

export function summarizeBackup(values: Record<string, string>, exportedAt: number | null = null): BackupSummary {
  const countArray = (k: string): number => {
    const parsed = parse(values[k] ?? null)
    return Array.isArray(parsed) ? parsed.length : 0
  }
  const countObj = (k: string): number => {
    const parsed = parse(values[k] ?? null)
    return isObj(parsed) ? Object.keys(parsed).length : 0
  }
  return {
    exportedAt,
    presets: countArray(KEYS.savedCycles) + countArray(KEYS.savedBlends) + countObj(KEYS.savedPeptides),
    logEntries: countArray(KEYS.log),
    vials: countArray(KEYS.vials),
    reminders: countArray(KEYS.reminders),
  }
}

/** Only known keys holding well-formed JSON of the expected container type are accepted. */
export function readBackup(text: string): BackupRead {
  if (text.length > MAX_BACKUP_CHARS) return { ok: false, message: 'That file is too large to be a backup.' }
  let root: unknown
  try {
    root = JSON.parse(text)
  } catch {
    return { ok: false, message: "That file isn't a valid backup." }
  }
  if (!isObj(root)) return { ok: false, message: "That file isn't a valid backup." }
  const format = typeof root.format === 'number' ? root.format : -1
  if (!Number.isInteger(format) || format < 1) return { ok: false, message: "That file isn't a Dosage Calculator backup." }
  if (format > BACKUP_FORMAT) return { ok: false, message: 'That backup came from a newer version of the app.' }
  if (!isObj(root.data)) return { ok: false, message: "That file isn't a valid backup." }
  const values: Record<string, string> = {}
  for (const key of BACKUP_KEYS) {
    if (!(key in root.data)) continue
    const v = root.data[key]
    const s = typeof v === 'string' ? v : JSON.stringify(v)
    try {
      const parsed = JSON.parse(s)
      if (ARRAY_BACKUP_KEYS.has(key)) {
        if (!Array.isArray(parsed)) throw new Error()
      } else {
        if (!isObj(parsed)) throw new Error()
      }
    } catch {
      return { ok: false, message: "That file isn't a valid backup." }
    }
    values[key] = s
  }
  if (Object.keys(values).length === 0) return { ok: false, message: 'That backup has nothing to restore.' }
  return { ok: true, values }
}

export function replaceAll(values: Record<string, string>): boolean {
  let ok = true
  for (const key of BACKUP_KEYS) {
    if (!setRaw(key, values[key] ?? null)) ok = false
  }
  return ok
}
