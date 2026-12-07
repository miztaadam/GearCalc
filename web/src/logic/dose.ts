// Port of DoseCalculator.kt: pure calculation logic, no UI or storage.

export interface FrequencyOption {
  /** Stored in saved data, so changing the wording would orphan existing presets. */
  label: string
  pinsPerWeek: number
  shortLabel: string
}

/** markMl is the assumed spacing of printed marks; real syringes can differ. */
export interface SyringeOption {
  label: string
  capacityMl: number
  isU100: boolean
  markMl: number
  majorMarkMl: number
}

export const SYRINGE_OPTIONS: SyringeOption[] = [
  { label: '0.3 mL Insulin (30u)', capacityMl: 0.3, isU100: true, markMl: 0.01, majorMarkMl: 0.05 },
  { label: '0.5 mL Insulin (50u)', capacityMl: 0.5, isU100: true, markMl: 0.01, majorMarkMl: 0.1 },
  { label: '1.0 mL Insulin (100u)', capacityMl: 1.0, isU100: true, markMl: 0.02, majorMarkMl: 0.1 },
  { label: '3.0 mL Luer', capacityMl: 3.0, isU100: false, markMl: 0.1, majorMarkMl: 0.5 },
]
export const DEFAULT_SYRINGE = SYRINGE_OPTIONS[2]

export const FREQUENCY_OPTIONS: FrequencyOption[] = [
  { label: 'Once Weekly (1x/wk)', pinsPerWeek: 1.0, shortLabel: 'Once weekly' },
  { label: 'Twice Weekly (2x/wk)', pinsPerWeek: 2.0, shortLabel: 'Twice weekly' },
  { label: 'Every 3 Days (E3D)', pinsPerWeek: 7.0 / 3.0, shortLabel: 'Every 3 days' },
  { label: 'Every Other Day (EOD)', pinsPerWeek: 3.5, shortLabel: 'Every 2 days' },
  { label: 'Daily (ED)', pinsPerWeek: 7.0, shortLabel: 'Daily' },
]
export const DEFAULT_FREQUENCY = FREQUENCY_OPTIONS[1]

export const EPSILON = 1e-9
const OFF_MARK_WARNING_FRACTION = 0.05

export const syringeFor = (label: string | undefined | null): SyringeOption | undefined =>
  SYRINGE_OPTIONS.find((it) => it.label === label)

export const frequencyFor = (label: string | undefined | null): FrequencyOption | undefined =>
  FREQUENCY_OPTIONS.find((it) => it.label === label)

// ────────────────────────────────────────────────
// Number formatting (Locale.US style)
// ────────────────────────────────────────────────

/** Kotlin's %.Nf rounds half up; toFixed can round 0.125 down, so nudge by a tiny amount first. */
export function fixed(value: number, digits: number): string {
  if (!Number.isFinite(value)) return String(value)
  const nudge = Math.sign(value) * Number.EPSILON * Math.max(1, Math.abs(value)) * 4
  const out = (value + nudge).toFixed(digits)
  return out === '-0' || /^-0\.0*$/.test(out) ? out.slice(1) : out
}

// ────────────────────────────────────────────────
// Input validation
// ────────────────────────────────────────────────

export type DecimalInput = { ok: true; value: number } | { ok: false; message: string }

const PLAIN_DECIMAL = /^(\d+\.?\d*|\.\d+)$/
const THOUSANDS_GROUPED = /^[1-9]\d{0,2}(,\d{3})+$/

/** Keeps the comma so that parsePositive can read it, rather than dropping it and turning 2,5 into 25. */
export const sanitizeDecimalInput = (raw: string): string => raw.replace(/[^0-9.,]/g, '')

export function parsePositive(input: string): DecimalInput {
  const text = input.trim()
  if (text === '') return { ok: false, message: 'Required' }
  if (THOUSANDS_GROUPED.test(text)) return { ok: false, message: 'Use 1.5 or 1500' }
  const normalized = text.replace(/,/g, '.')
  if (!PLAIN_DECIMAL.test(normalized)) return { ok: false, message: 'Not a number' }
  const value = Number(normalized)
  if (!Number.isFinite(value)) return { ok: false, message: 'Not a number' }
  if (value <= 0) return { ok: false, message: 'Must be above 0' }
  return { ok: true, value }
}

export const positiveOrNull = (input: string): number | null => {
  const parsed = parsePositive(input)
  return parsed.ok ? parsed.value : null
}

export const fieldError = (input: string): string | null => {
  const parsed = parsePositive(input)
  return parsed.ok ? null : parsed.message
}

export type CalcResult<T> = { ok: true; value: T } | { ok: false; problems: string[] }

class ProblemCollector {
  problems: string[] = []

  positive(label: string, input: string): number {
    const parsed = parsePositive(input)
    if (parsed.ok) return parsed.value
    this.problems.push(`${label}: ${parsed.message}`)
    return 0
  }
}

// ────────────────────────────────────────────────
// Syringe readings
// ────────────────────────────────────────────────

export interface SyringeReading {
  exactMl: number
  markMl: number
  overCapacity: boolean
  belowSmallestMark: boolean
}

export const offMarkFraction = (r: SyringeReading): number =>
  r.exactMl > 0 ? Math.abs(r.markMl - r.exactMl) / r.exactMl : 0

export function readSyringe(volumeMl: number, syringe: SyringeOption): SyringeReading {
  // A dose exactly between two marks takes the lower one, so the mark never suggests more than the target.
  const marks = Math.ceil(volumeMl / syringe.markMl - 0.5 - EPSILON)
  return {
    exactMl: volumeMl,
    markMl: marks * syringe.markMl,
    overCapacity: volumeMl > syringe.capacityMl + EPSILON,
    belowSmallestMark: marks === 0,
  }
}

export const formatVolume = (volumeMl: number, syringe: SyringeOption): string =>
  syringe.isU100
    ? `${fixed(volumeMl * 100, 1)} u (${fixed(volumeMl, 3)} mL)`
    : `${fixed(volumeMl, 3)} mL`

export const formatDoseCount = (doses: number): string =>
  doses === 1 ? '1 dose' : `${doses} doses`

/** For prefilling number fields: 0.125 stays as it is and 150.000 becomes 150. */
export const trimNumber = (value: number): string =>
  fixed(value, 3).replace(/0+$/, '').replace(/\.$/, '')

export const formatMark = (volumeMl: number, syringe: SyringeOption): string =>
  syringe.isU100 ? `${fixed(volumeMl * 100, 0)} u` : `${fixed(volumeMl, 1)} mL`

export type WarningSeverity = 'critical' | 'advisory'

export function classifyWarning(warning: string): WarningSeverity {
  if (
    warning.startsWith('Over capacity') ||
    warning.startsWith('Too small to measure') ||
    warning.startsWith('Dose exceeds vial') ||
    warning.includes('(0 at nearest mark)')
  ) {
    return 'critical'
  }
  return 'advisory'
}

export function readingWarnings(reading: SyringeReading, syringe: SyringeOption): string[] {
  const warnings: string[] = []
  if (reading.overCapacity) {
    warnings.push(
      `Over capacity: won't fit in a ${syringe.label}. Split the dose or use a larger syringe.`,
    )
    return warnings
  }
  if (reading.belowSmallestMark) {
    warnings.push('Too small to measure: below the smallest mark on this syringe.')
  } else if (offMarkFraction(reading) > OFF_MARK_WARNING_FRACTION) {
    warnings.push(`The nearest mark is ${fixed(offMarkFraction(reading) * 100, 0)}% away from this dose.`)
  }
  return warnings
}

export function peptideWarnings(result: PeptideResult, syringe: SyringeOption): string[] {
  const warnings: string[] = []
  if (result.dosesInVial === 0) {
    warnings.push('Dose exceeds vial contents: this draw is larger than the entire reconstituted vial.')
  }
  return [...warnings, ...readingWarnings(result.reading, syringe)]
}

export function blendWarnings(result: BlendResult, syringe: SyringeOption): string[] {
  const warnings: string[] = []
  if (result.dosesInVial === 0) {
    warnings.push('Dose exceeds vial contents: this draw is larger than the entire reconstituted vial.')
  }
  return [...warnings, ...readingWarnings(result.reading, syringe)]
}

/** Total-volume warnings plus per-compound mark warnings for multi-compound stacks. */
export function stackWarnings(result: StackResult, syringe: SyringeOption): string[] {
  const warnings = readingWarnings(result.total, syringe)
  if (result.total.overCapacity || result.lines.length <= 1) return warnings
  for (let i = 0; i < result.lines.length; i++) {
    const line = result.lines[i]
    const label = line.name.trim() || `Compound ${i + 1}`
    if (line.markDeliveredMg <= EPSILON) {
      warnings.push(`${label}: too small to measure on this syringe (0 at nearest mark).`)
    } else if (line.pinMg > 0) {
      const errorFraction = Math.abs(line.markDeliveredMg - line.pinMg) / line.pinMg
      if (errorFraction > OFF_MARK_WARNING_FRACTION) {
        warnings.push(`${label}: nearest mark is ${fixed(errorFraction * 100, 0)}% away from target dose.`)
      }
    }
  }
  return warnings
}

/**
 * Recommends a better syringe when the current one is over capacity, below its smallest mark,
 * or more than 5% off the nearest printed mark. Returns null if the current syringe is already suitable
 * or no available syringe improves on it.
 */
export function recommendSyringe(volumeMl: number, current: SyringeOption): SyringeOption | null {
  if (!Number.isFinite(volumeMl) || volumeMl <= 0) return null
  const curReading = readSyringe(volumeMl, current)
  const curErr = offMarkFraction(curReading)
  const needsSwitch = curReading.overCapacity || curReading.belowSmallestMark || curErr > OFF_MARK_WARNING_FRACTION
  if (!needsSwitch) return null

  const candidates = SYRINGE_OPTIONS.filter((s) => {
    const r = readSyringe(volumeMl, s)
    return !r.overCapacity && !r.belowSmallestMark
  })
  if (candidates.length === 0) return null

  candidates.sort((a, b) => {
    const errA = offMarkFraction(readSyringe(volumeMl, a))
    const errB = offMarkFraction(readSyringe(volumeMl, b))
    if (Math.abs(errA - errB) > 0.005) return errA - errB
    return a.capacityMl - b.capacityMl
  })
  const best = candidates[0]
  if (best.label === current.label) return null
  if (curReading.overCapacity || curReading.belowSmallestMark) return best
  const bestErr = offMarkFraction(readSyringe(volumeMl, best))
  return bestErr + EPSILON < curErr ? best : null
}

const CLEAN_BAC_CANDIDATES = [1, 1.5, 2, 2.5, 3, 4, 5]

/**
 * Suggests a practical BAC water volume (mL) that lands on a clean printed syringe mark
 * with comfortable visual resolution. Returns null if inputs are invalid or no candidate fits.
 */
export function suggestCleanBacWater(
  vialMg: number,
  doseMcg: number,
  syringe: SyringeOption,
): { bacMl: number; drawMl: number } | null {
  if (!Number.isFinite(vialMg) || vialMg <= 0 || !Number.isFinite(doseMcg) || doseMcg <= 0) return null
  const totalMcg = vialMg * 1000
  if (doseMcg > totalMcg + EPSILON) return null

  let best: { bacMl: number; drawMl: number; score: number } | null = null
  for (const bacMl of CLEAN_BAC_CANDIDATES) {
    const drawMl = (doseMcg * bacMl) / totalMcg
    const r = readSyringe(drawMl, syringe)
    if (r.overCapacity || r.belowSmallestMark) continue
    const err = offMarkFraction(r)
    if (err > 0.005) continue
    // Prefer draws in a comfortable mid-barrel range (around 0.10–0.25 mL on U100, or 25% of capacity).
    const idealMl = syringe.isU100 ? Math.min(0.15, syringe.capacityMl * 0.4) : syringe.capacityMl * 0.25
    const score = Math.abs(drawMl - idealMl) + (drawMl < 0.05 ? 0.5 : 0)
    if (!best || score < best.score) best = { bacMl, drawMl, score }
  }
  return best ? { bacMl: best.bacMl, drawMl: best.drawMl } : null
}

const wholeDoses = (totalMl: number, drawMl: number): number =>
  Math.floor(totalMl / drawMl + EPSILON)

// ────────────────────────────────────────────────
// Peptide reconstitution
// ────────────────────────────────────────────────

export interface PeptideResult {
  concMcgPerMl: number
  drawMl: number
  reading: SyringeReading
  markDoseMcg: number
  dosesInVial: number
  weeksOfSupply: number
}

export function calculatePeptide(
  vialMgInput: string,
  bacWaterMlInput: string,
  doseMcgInput: string,
  syringe: SyringeOption,
  pinsPerWeek: number,
): CalcResult<PeptideResult> {
  const c = new ProblemCollector()
  const vialMg = c.positive('Vial', vialMgInput)
  const bacWaterMl = c.positive('BAC water', bacWaterMlInput)
  const doseMcg = c.positive('Dose', doseMcgInput)
  if (c.problems.length) return { ok: false, problems: c.problems }

  const concMcgPerMl = (vialMg * 1000) / bacWaterMl
  const drawMl = doseMcg / concMcgPerMl
  const reading = readSyringe(drawMl, syringe)
  const dosesInVial = wholeDoses(bacWaterMl, drawMl)
  return {
    ok: true,
    value: {
      concMcgPerMl,
      drawMl,
      reading,
      markDoseMcg: reading.markMl * concMcgPerMl,
      dosesInVial,
      weeksOfSupply: dosesInVial / pinsPerWeek,
    },
  }
}

// ────────────────────────────────────────────────
// Multi-peptide blend
// ────────────────────────────────────────────────

export interface BlendInput {
  name: string
  mgInput: string
}

export interface BlendLine {
  name: string
  concMcgPerMl: number
  deliveredMcg: number
  markDeliveredMcg: number
}

export interface BlendResult {
  drawMl: number
  reading: SyringeReading
  dosesInVial: number
  weeksOfSupply: number
  lines: BlendLine[]
}

export function calculateBlend(
  peptides: BlendInput[],
  bacWaterMlInput: string,
  targetDoseInput: string,
  primaryIndex: number,
  syringe: SyringeOption,
  pinsPerWeek: number,
): CalcResult<BlendResult> {
  const c = new ProblemCollector()
  const bacWaterMl = c.positive('BAC water', bacWaterMlInput)
  const targetDoseMcg = c.positive('Target dose', targetDoseInput)
  const amountsMg = peptides.map((p) => c.positive(p.name.trim() || 'Peptide', p.mgInput))
  if (!Number.isInteger(primaryIndex) || primaryIndex < 0 || primaryIndex >= peptides.length) {
    c.problems.push('Choose which peptide the dose is based on')
  }
  if (c.problems.length) return { ok: false, problems: c.problems }

  const concentrations = amountsMg.map((mg) => (mg * 1000) / bacWaterMl)
  const drawMl = targetDoseMcg / concentrations[primaryIndex]
  const reading = readSyringe(drawMl, syringe)
  const dosesInVial = wholeDoses(bacWaterMl, drawMl)
  return {
    ok: true,
    value: {
      drawMl,
      reading,
      dosesInVial,
      weeksOfSupply: dosesInVial / pinsPerWeek,
      lines: peptides.map((p, idx) => ({
        name: p.name,
        concMcgPerMl: concentrations[idx],
        deliveredMcg: concentrations[idx] * drawMl,
        markDeliveredMcg: concentrations[idx] * reading.markMl,
      })),
    },
  }
}

/** Where the primary peptide ends up after removing removedIndex, or -1 if it was the one removed. */
export function primaryIndexAfterRemoval(primaryIndex: number, removedIndex: number): number {
  if (removedIndex === primaryIndex) return -1
  if (removedIndex < primaryIndex) return primaryIndex - 1
  return primaryIndex
}

// ────────────────────────────────────────────────
// Oil stack
// ────────────────────────────────────────────────

export interface CompoundInput {
  name: string
  concInput: string
  weeklyDoseInput: string
  vialMlInput: string
}

export interface CompoundLine {
  name: string
  pinMg: number
  drawMl: number
  reading: SyringeReading
  markDeliveredMg: number
  weeksOfSupply: number
  mlForCycle: number
  vialsForCycle: number
}

export interface StackResult {
  lines: CompoundLine[]
  totalPins: number
  total: SyringeReading
}

export function calculateStack(
  compounds: CompoundInput[],
  syringe: SyringeOption,
  frequency: FrequencyOption,
  cycleWeeksInput: string,
): CalcResult<StackResult> {
  const c = new ProblemCollector()
  const cycleWeeks = c.positive('Length', cycleWeeksInput)
  const parsed = compounds.map((compound, idx) => {
    const label = compound.name.trim() || `Compound ${idx + 1}`
    return [
      c.positive(`${label} concentration`, compound.concInput),
      c.positive(`${label} weekly dose`, compound.weeklyDoseInput),
      c.positive(`${label} vial`, compound.vialMlInput),
    ] as const
  })
  if (compounds.length === 0) c.problems.push('Add at least one compound')
  if (c.problems.length) return { ok: false, problems: c.problems }

  const totalPins = Math.floor(cycleWeeks * frequency.pinsPerWeek + EPSILON)
  if (totalPins < 1) return { ok: false, problems: ['Length: Too short for even one injection'] }
  let runningMl = 0
  let previousMarkMl = 0
  const lines = compounds.map((compound, idx): CompoundLine => {
    const [conc, weeklyMg, vialMl] = parsed[idx]
    const pinMg = weeklyMg / frequency.pinsPerWeek
    const drawMl = pinMg / conc
    runningMl += drawMl
    const reading = readSyringe(runningMl, syringe)
    const markDeliveredMg = (reading.markMl - previousMarkMl) * conc
    previousMarkMl = reading.markMl
    const mlForCycle = drawMl * totalPins
    return {
      name: compound.name,
      pinMg,
      drawMl,
      reading,
      markDeliveredMg,
      weeksOfSupply: wholeDoses(vialMl, drawMl) / frequency.pinsPerWeek,
      mlForCycle,
      vialsForCycle: Math.ceil(mlForCycle / vialMl - EPSILON),
    }
  })
  return { ok: true, value: { lines, totalPins, total: lines[lines.length - 1].reading } }
}

// ────────────────────────────────────────────────
// Presets (same shapes the Android app stores)
// ────────────────────────────────────────────────

export interface CompoundDataDto {
  name: string
  conc: string
  dose: string
  vialMl: string
}

export interface SavedCycleDto {
  cycleName: string
  syringeLabel: string
  frequencyLabel: string
  lengthWeeks: string
  compounds: CompoundDataDto[]
}

export interface BlendPeptideDto {
  name: string
  mg: string
}

export interface SavedBlendDto {
  presetName: string
  bacWater: string
  targetDose: string
  primaryIndex: number
  frequencyLabel: string
  syringeLabel: string
  peptides: BlendPeptideDto[]
}

export interface SavedPeptideDto {
  presetName: string
  name: string
  vial: string
  bac: string
  dose: string
  syringeLabel: string
  frequencyLabel: string
}

/** What a calculator hands to the log form. A multi-compound stack lists one draw per compound. */
export interface LogDoseRequest {
  compound: string
  doseAmount: string
  doseUnit: string
  volumeMl: number
  vialName?: string
  vialDraws?: [string, number][]
}

/** One injection of the whole stack. Only a multi-compound stack needs separate vial draws. */
export const stackLogRequest = (stack: StackResult): LogDoseRequest => {
  const names = stack.lines.map((l, i) => l.name.trim() || `Compound ${i + 1}`)
  return {
    compound: names.join(' + '),
    doseAmount: trimNumber(stack.lines.reduce((sum, l) => sum + l.pinMg, 0)),
    doseUnit: 'mg',
    volumeMl: stack.total.exactMl,
    vialDraws: stack.lines.length > 1 ? stack.lines.map((l, i) => [names[i], l.drawMl]) : [],
  }
}

const presetInputs = (preset: SavedCycleDto): CompoundInput[] =>
  preset.compounds.map((it) => ({
    name: it.name,
    concInput: it.conc,
    weeklyDoseInput: it.dose,
    vialMlInput: it.vialMl,
  }))

/** Null if the preset's saved numbers can't be calculated. */
export function presetLogRequest(preset: SavedCycleDto, frequency: FrequencyOption): LogDoseRequest | null {
  // Length doesn't change the dose per injection, and older presets may not have one.
  const result = calculateStack(presetInputs(preset), DEFAULT_SYRINGE, frequency, '1')
  return result.ok ? stackLogRequest(result.value) : null
}

// ────────────────────────────────────────────────
// Vial duration
// ────────────────────────────────────────────────

export const vialLastsLabel = (weeks: number): string => `Vial lasts ~${fixed(weeks, 1)} wks`

/** A stack's vials run out at different times, so this reports the first one to go. */
export function stackLastsLabel(result: StackResult): string {
  const shortest = Math.min(...result.lines.map((l) => l.weeksOfSupply))
  return result.lines.length === 1 ? vialLastsLabel(shortest) : `First vial lasts ~${fixed(shortest, 1)} wks`
}

/** Presets saved before schedules were stored have no frequency, so these return null for them. */
export function cycleLastsLabel(preset: SavedCycleDto): string | null {
  const frequency = frequencyFor(preset.frequencyLabel)
  if (!frequency) return null
  const result = calculateStack(presetInputs(preset), DEFAULT_SYRINGE, frequency, '1')
  return result.ok ? stackLastsLabel(result.value) : null
}

export function blendLastsLabel(preset: SavedBlendDto): string | null {
  const frequency = frequencyFor(preset.frequencyLabel)
  if (!frequency) return null
  const result = calculateBlend(
    preset.peptides.map((p) => ({ name: p.name, mgInput: p.mg })),
    preset.bacWater,
    preset.targetDose,
    preset.primaryIndex,
    DEFAULT_SYRINGE,
    frequency.pinsPerWeek,
  )
  return result.ok ? vialLastsLabel(result.value.weeksOfSupply) : null
}

export function peptideLastsLabel(preset: SavedPeptideDto): string | null {
  const frequency = frequencyFor(preset.frequencyLabel)
  if (!frequency) return null
  const result = calculatePeptide(preset.vial, preset.bac, preset.dose, DEFAULT_SYRINGE, frequency.pinsPerWeek)
  return result.ok ? vialLastsLabel(result.value.weeksOfSupply) : null
}

// ────────────────────────────────────────────────
// Scheduling
// ────────────────────────────────────────────────

/** Steps in calendar days so the clock time survives DST. */
export function addDays(startMillis: number, days: number): number {
  const d = new Date(startMillis)
  d.setDate(d.getDate() + days)
  return d.getTime()
}

/** Spreads doses over whole days, so twice weekly lands on days 0, 3, 7, 10, 14 rather than drifting by 12 hours. */
export function occurrenceDayOffset(index: number, pinsPerWeek: number, weekOffsets: number[] = []): number {
  if (weekOffsets.length === 0) return Math.floor((index * 7) / pinsPerWeek + EPSILON)
  return Math.floor(index / weekOffsets.length) * 7 + weekOffsets[index % weekOffsets.length]
}

export const occurrenceAt = (
  startMillis: number,
  pinsPerWeek: number,
  index: number,
  weekOffsets: number[] = [],
): number => addDays(startMillis, occurrenceDayOffset(index, pinsPerWeek, weekOffsets))

/** The first occurrence strictly after afterMillis, or null once maxOccurrences have passed. */
export function nextOccurrence(
  startMillis: number,
  pinsPerWeek: number,
  afterMillis: number,
  maxOccurrences: number | null = null,
  weekOffsets: number[] = [],
): number | null {
  // Jump close to the target instead of stepping from the first dose every time.
  let index = Math.max(0, Math.floor(((afterMillis - startMillis) / 86_400_000) * (pinsPerWeek / 7)) - 2)
  if (maxOccurrences !== null) index = Math.min(index, maxOccurrences)
  while (maxOccurrences === null || index < maxOccurrences) {
    const at = occurrenceAt(startMillis, pinsPerWeek, index, weekOffsets)
    if (at > afterMillis) return at
    index++
  }
  return null
}

/** Sites never used come first, then whichever was used longest ago. */
export function suggestNextSite(sites: string[], usedNewestFirst: string[]): string | null {
  const unused = sites.find((s) => !usedNewestFirst.includes(s))
  if (unused !== undefined) return unused
  let best: string | null = null
  let bestIndex = -Infinity
  for (const s of sites) {
    const i = usedNewestFirst.indexOf(s)
    if (i > bestIndex) {
      bestIndex = i
      best = s
    }
  }
  return best
}
