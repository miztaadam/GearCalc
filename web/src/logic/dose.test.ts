// Port of app/src/test/.../DoseCalculatorTest.kt
import { describe, expect, it } from 'vitest'
import {
  FREQUENCY_OPTIONS,
  SYRINGE_OPTIONS,
  blendLastsLabel,
  blendWarnings,
  calculateBlend,
  calculatePeptide,
  calculateStack,
  classifyWarning,
  cycleLastsLabel,
  fieldError,
  formatVolume,
  nextOccurrence,
  occurrenceDayOffset,
  parsePositive,
  peptideLastsLabel,
  peptideWarnings,
  primaryIndexAfterRemoval,
  readSyringe,
  readingWarnings,
  recommendSyringe,
  sanitizeDecimalInput,
  stackLogRequest,
  stackWarnings,
  suggestCleanBacWater,
  suggestNextSite,
  type BlendInput,
  type BlendPeptideDto,
  type CalcResult,
  type CompoundDataDto,
  type CompoundInput,
  type SavedBlendDto,
  type SavedCycleDto,
  type SavedPeptideDto,
} from './dose'

const insulin30 = SYRINGE_OPTIONS[0]
const insulin100 = SYRINGE_OPTIONS[2]
const luer3 = SYRINGE_OPTIONS[3]
const twiceWeekly = FREQUENCY_OPTIONS[1]
const every3Days = FREQUENCY_OPTIONS[2]
const daily = FREQUENCY_OPTIONS[4]

function ok<T>(r: CalcResult<T>): T {
  if (!r.ok) throw new Error(`expected Ok, got problems: ${r.problems.join('; ')}`)
  return r.value
}
function problems<T>(r: CalcResult<T>): string[] {
  if (r.ok) throw new Error('expected Invalid')
  return r.problems
}
function value(input: string): number {
  const p = parsePositive(input)
  if (!p.ok) throw new Error(`expected Valid, got ${p.message}`)
  return p.value
}

describe('input parsing', () => {
  it('comma decimal is not turned into a tenfold dose', () => {
    expect(sanitizeDecimalInput('2,5')).toBe('2,5')
    expect(value(sanitizeDecimalInput('2,5'))).toBe(2.5)
    expect(value('0,125')).toBe(0.125)
  })

  it('thousands grouping is rejected rather than guessed', () => {
    expect(fieldError('1,500')).toBe('Use 1.5 or 1500')
    expect(fieldError('2,000,000')).toBe('Use 1.5 or 1500')
  })

  it('invalid input is reported, not treated as zero', () => {
    expect(fieldError('')).toBe('Required')
    expect(fieldError('   ')).toBe('Required')
    expect(fieldError('1.2.3')).toBe('Not a number')
    expect(fieldError('.')).toBe('Not a number')
    expect(fieldError('1e5')).toBe('Not a number')
    expect(fieldError('0')).toBe('Must be above 0')
    expect(fieldError('0.0')).toBe('Must be above 0')
  })

  it('plain numbers parse', () => {
    expect(fieldError('250')).toBeNull()
    expect(value('.5')).toBe(0.5)
    expect(value('2.')).toBe(2.0)
  })
})

describe('syringe readings', () => {
  it('over capacity is flagged', () => {
    expect(readSyringe(0.31, insulin30).overCapacity).toBe(true)
    expect(readSyringe(0.3, insulin30).overCapacity).toBe(false)
  })

  it('reading rounds to nearest mark', () => {
    const reading = readSyringe(0.137, insulin100)
    expect(reading.markMl).toBeCloseTo(0.14, 9)
    expect(reading.belowSmallestMark).toBe(false)
  })

  it('dose below smallest mark is flagged', () => {
    const reading = readSyringe(0.005, insulin100)
    expect(reading.belowSmallestMark).toBe(true)
    const warnings = readingWarnings(reading, insulin100)
    expect(warnings).toHaveLength(1)
    expect(warnings[0].startsWith('Too small')).toBe(true)
  })

  it('large rounding error produces warning', () => {
    const warnings = readingWarnings(readSyringe(0.03, insulin100), insulin100)
    expect(warnings).toHaveLength(1)
    expect(warnings[0]).toContain('33%')
  })

  it('dose between two marks takes the lower one', () => {
    expect(readSyringe(0.05, insulin100).markMl).toBeCloseTo(0.04, 9)
    expect(readSyringe(0.03, insulin100).markMl).toBeCloseTo(0.02, 9)
  })

  it('U100 and Luer format differently', () => {
    expect(formatVolume(0.125, insulin100)).toBe('12.5 u (0.125 mL)')
    expect(formatVolume(0.125, luer3)).toBe('0.125 mL')
  })
})

describe('peptide', () => {
  it('draw matches hand calculation', () => {
    // 5 mg in 2 mL is 2500 mcg/mL, so 250 mcg is 0.1 mL.
    const result = ok(calculatePeptide('5', '2.0', '250', insulin100, 2.0))
    expect(result.concMcgPerMl).toBeCloseTo(2500, 9)
    expect(result.drawMl).toBeCloseTo(0.1, 9)
    expect(result.dosesInVial).toBe(20)
    expect(result.markDoseMcg).toBeCloseTo(250, 6)
    expect(result.weeksOfSupply).toBeCloseTo(10, 9)
  })

  it('peptide with no water is invalid, not zero units', () => {
    expect(problems(calculatePeptide('5', '', '250', insulin100, 2.0))).toEqual(['BAC water: Required'])
  })

  it('peptide dose above capacity is flagged', () => {
    expect(ok(calculatePeptide('1', '1', '500', insulin30, 2.0)).reading.overCapacity).toBe(true)
  })
})

describe('vial duration on presets', () => {
  const twiceWeeklyLabel = 'Twice Weekly (2x/wk)'
  const peptidePreset: SavedPeptideDto = {
    presetName: 'P', name: 'BPC-157', vial: '5', bac: '2.0', dose: '250', syringeLabel: '', frequencyLabel: twiceWeeklyLabel,
  }

  it('peptide preset shows how long its vial lasts', () => {
    expect(peptideLastsLabel(peptidePreset)).toBe('Vial lasts ~10.0 wks')
  })

  it('blend preset uses its dose basis', () => {
    const peptides: BlendPeptideDto[] = [{ name: 'A', mg: '5' }, { name: 'B', mg: '10' }]
    const byA: SavedBlendDto = {
      presetName: 'B', bacWater: '2', targetDose: '250', primaryIndex: 0, frequencyLabel: twiceWeeklyLabel, syringeLabel: '', peptides,
    }
    expect(blendLastsLabel(byA)).toBe('Vial lasts ~10.0 wks')
    expect(blendLastsLabel({ ...byA, primaryIndex: 1 })).toBe('Vial lasts ~20.0 wks')
  })

  it('stack preset reports the first vial to run out', () => {
    // 0.6 mL and 0.5 mL per pin from 10 mL vials: 16 and 20 whole doses, or 8 and 10 weeks.
    const compounds: CompoundDataDto[] = [
      { name: 'A', conc: '250', dose: '300', vialMl: '10' },
      { name: 'B', conc: '200', dose: '200', vialMl: '10' },
    ]
    const preset: SavedCycleDto = { cycleName: 'S', syringeLabel: '', frequencyLabel: twiceWeeklyLabel, lengthWeeks: '', compounds }
    expect(cycleLastsLabel(preset)).toBe('First vial lasts ~8.0 wks')
    expect(cycleLastsLabel({ ...preset, compounds: compounds.slice(0, 1) })).toBe('Vial lasts ~8.0 wks')
  })

  it('presets without a schedule or valid inputs show no duration', () => {
    const noSchedule = { ...peptidePreset, frequencyLabel: '' }
    expect(peptideLastsLabel(noSchedule)).toBeNull()
    expect(peptideLastsLabel({ ...noSchedule, frequencyLabel: twiceWeeklyLabel, bac: '' })).toBeNull()
  })
})

describe('blend', () => {
  const blend: BlendInput[] = [{ name: 'BPC-157', mgInput: '5' }, { name: 'TB-500', mgInput: '10' }]

  it('dose follows chosen peptide', () => {
    const byFirst = ok(calculateBlend(blend, '2', '250', 0, insulin100, 2.0))
    expect(byFirst.drawMl).toBeCloseTo(0.1, 9)
    expect(byFirst.lines[1].deliveredMcg).toBeCloseTo(500, 6)

    const bySecond = ok(calculateBlend(blend, '2', '250', 1, insulin100, 2.0))
    expect(bySecond.drawMl).toBeCloseTo(0.05, 9)
    expect(bySecond.lines[0].deliveredMcg).toBeCloseTo(125, 6)
  })

  it('supply uses whole doses', () => {
    const result = ok(calculateBlend(blend, '2', '250', 0, insulin100, 2.0))
    expect(result.dosesInVial).toBe(20)
    expect(result.weeksOfSupply).toBeCloseTo(10, 9)
  })

  it('rejects missing primary', () => {
    expect(calculateBlend(blend, '2', '250', 5, insulin100, 2.0).ok).toBe(false)
  })

  it('removing peptide above primary keeps same peptide', () => {
    expect(primaryIndexAfterRemoval(2, 0)).toBe(1)
  })

  it('removing peptide below primary leaves index alone', () => {
    expect(primaryIndexAfterRemoval(1, 2)).toBe(1)
  })

  it('removing primary is reported', () => {
    expect(primaryIndexAfterRemoval(1, 1)).toBe(-1)
  })
})

describe('stack', () => {
  const stack: CompoundInput[] = [
    { name: 'A', concInput: '250', weeklyDoseInput: '300', vialMlInput: '10' },
    { name: 'B', concInput: '200', weeklyDoseInput: '200', vialMlInput: '10' },
  ]

  it('cumulative draw matches hand calculation', () => {
    // Twice weekly: A is 150 mg at 250 mg/mL (0.6 mL), B is 100 mg at 200 mg/mL (0.5 mL).
    const result = ok(calculateStack(stack, luer3, twiceWeekly, '12'))
    expect(result.lines[0].drawMl).toBeCloseTo(0.6, 9)
    expect(result.lines[1].reading.exactMl).toBeCloseTo(1.1, 9)
    expect(result.totalPins).toBe(24)
  })

  it('flags total above syringe capacity', () => {
    const result = ok(calculateStack(stack, insulin100, twiceWeekly, '12'))
    expect(result.lines[0].reading.overCapacity).toBe(false)
    expect(result.total.overCapacity).toBe(true)
  })

  it('vials for cycle round up', () => {
    // 0.6 mL x 24 pins = 14.4 mL, which takes two 10 mL vials.
    const line = ok(calculateStack(stack, luer3, twiceWeekly, '12')).lines[0]
    expect(line.mlForCycle).toBeCloseTo(14.4, 9)
    expect(line.vialsForCycle).toBe(2)
  })

  it('vials for cycle do not round up on floating point noise', () => {
    const exact: CompoundInput[] = [{ name: 'A', concInput: '100', weeklyDoseInput: '100', vialMlInput: '12' }]
    // 0.5 mL x 24 pins is exactly one 12 mL vial.
    expect(ok(calculateStack(exact, luer3, twiceWeekly, '12')).lines[0].vialsForCycle).toBe(1)
  })

  it('schedule with fractional frequency keeps exact pin count', () => {
    expect(ok(calculateStack(stack, luer3, every3Days, '12')).totalPins).toBe(28)
  })

  it('blank cycle length is invalid, not assumed to be twelve weeks', () => {
    expect(problems(calculateStack(stack, luer3, twiceWeekly, ''))).toEqual(['Length: Required'])
  })

  it('blank vial is invalid, not assumed to be ten mL', () => {
    const blankVial: CompoundInput[] = [{ name: 'A', concInput: '250', weeklyDoseInput: '300', vialMlInput: '' }]
    expect(problems(calculateStack(blankVial, luer3, twiceWeekly, '12'))).toEqual(['A vial: Required'])
  })

  it('warns when a compound in a stack is too small to measure on the syringe', () => {
    const tinySecond: CompoundInput[] = [
      { name: 'Test', concInput: '250', weeklyDoseInput: '200', vialMlInput: '10' }, // 0.40 mL
      { name: 'Tiny', concInput: '250', weeklyDoseInput: '2', vialMlInput: '10' },   // 0.004 mL
    ]
    const result = ok(calculateStack(tinySecond, luer3, twiceWeekly, '12'))
    const warnings = stackWarnings(result, luer3)
    expect(warnings.some((w) => w.includes('Tiny') && w.includes('too small'))).toBe(true)
  })

  it('warns when a compound in a stack is significantly off the nearest mark', () => {
    const offMarkSecond: CompoundInput[] = [
      { name: 'Test', concInput: '250', weeklyDoseInput: '200', vialMlInput: '10' }, // 0.40 mL
      { name: 'Deca', concInput: '200', weeklyDoseInput: '60', vialMlInput: '10' },  // 0.15 mL -> rounds to 0.50 (0.10 mL, 33% off)
    ]
    const result = ok(calculateStack(offMarkSecond, luer3, twiceWeekly, '12'))
    const warnings = stackWarnings(result, luer3)
    expect(warnings.some((w) => w.includes('Deca') && w.includes('33%'))).toBe(true)
  })
})

describe('scheduling', () => {
  it('twice weekly alternates three and four days', () => {
    expect([0, 1, 2, 3, 4].map((i) => occurrenceDayOffset(i, 2.0))).toEqual([0, 3, 7, 10, 14])
  })

  it('every three days and every other day stay even', () => {
    expect([0, 1, 2, 3].map((i) => occurrenceDayOffset(i, 7.0 / 3.0))).toEqual([0, 3, 6, 9])
    expect([0, 1, 2, 3].map((i) => occurrenceDayOffset(i, 3.5))).toEqual([0, 2, 4, 6])
  })

  it('next occurrence is strictly after now', () => {
    // Kotlin used UTC; January has no DST transition in the test zone, so a day is 24 h here too.
    const start = new Date(2026, 0, 1, 9, 0).getTime()
    const dayMs = 86_400_000
    expect(nextOccurrence(start, daily.pinsPerWeek, start - 1)).toBe(start)
    expect(nextOccurrence(start, daily.pinsPerWeek, start)).toBe(start + dayMs)
  })

  it('reminder keeps clock time across daylight saving (run with TZ=Europe/London)', () => {
    // UK clocks go forward on 29 March 2026.
    const start = new Date(2026, 2, 28, 9, 0).getTime()
    const next = nextOccurrence(start, 7.0, start + 1000 * 60 * 60 * 25)
    expect(next).not.toBeNull()
    const reminder = new Date(next!)
    expect(reminder.getDate()).toBe(30)
    expect(reminder.getHours()).toBe(9)
  })

  it('site suggestion prefers unused, then oldest', () => {
    const sites = ['Left', 'Right', 'Abdomen']
    expect(suggestNextSite(sites, ['Left'])).toBe('Right')
    expect(suggestNextSite(sites, ['Abdomen', 'Right', 'Left', 'Right'])).toBe('Left')
    expect(suggestNextSite(sites, [])).toBe('Left')
  })
})

describe('dosing safety & helpers', () => {
  it('warns when a single peptide or blend dose exceeds the entire vial', () => {
    const pep = ok(calculatePeptide('5', '2', '6000', luer3, 2.0))
    expect(pep.dosesInVial).toBe(0)
    const pWarnings = peptideWarnings(pep, luer3)
    expect(pWarnings.some((w) => w.startsWith('Dose exceeds vial'))).toBe(true)

    const bl = ok(calculateBlend([{ name: 'BPC', mgInput: '5' }], '2', '6000', 0, luer3, 2.0))
    expect(bl.dosesInVial).toBe(0)
    const bWarnings = blendWarnings(bl, luer3)
    expect(bWarnings.some((w) => w.startsWith('Dose exceeds vial'))).toBe(true)
  })

  it('suppresses per-compound off-mark warnings when stack total is over capacity', () => {
    const overStack: CompoundInput[] = [
      { name: 'Test', concInput: '250', weeklyDoseInput: '500', vialMlInput: '10' }, // 1.0 mL
      { name: 'Tiny', concInput: '250', weeklyDoseInput: '2', vialMlInput: '10' }, // 0.004 mL
    ]
    const result = ok(calculateStack(overStack, insulin100, twiceWeekly, '12'))
    expect(result.total.overCapacity).toBe(true)
    const warnings = stackWarnings(result, insulin100)
    expect(warnings).toHaveLength(1)
    expect(warnings[0]).toContain('Over capacity')
  })

  it('guards against cycle lengths too short for even one injection', () => {
    const onceWeekly = FREQUENCY_OPTIONS[0]
    const one: CompoundInput[] = [{ name: 'Test', concInput: '250', weeklyDoseInput: '200', vialMlInput: '10' }]
    const res = calculateStack(one, insulin100, onceWeekly, '0.1')
    expect(res.ok).toBe(false)
    expect(problems(res)[0]).toContain('Length:')
  })

  it('recommends a better syringe when over capacity, too small, or off-mark', () => {
    expect(recommendSyringe(1.6, insulin100)?.label).toBe('3.0 mL Luer')
    expect(recommendSyringe(0.008, insulin100)?.label).toBe('0.3 mL Insulin (30u)')
    expect(recommendSyringe(0.03, insulin100)?.label).toBe('0.3 mL Insulin (30u)')
    expect(recommendSyringe(0.6, insulin100)).toBeNull()
    expect(recommendSyringe(4.5, luer3)).toBeNull()
  })

  it('suggests clean-mark BAC water volumes for peptides', () => {
    const suggestion = suggestCleanBacWater(5, 250, insulin100)
    expect(suggestion).not.toBeNull()
    expect(suggestion!.bacMl).toBe(2)
    expect(suggestion!.drawMl).toBeCloseTo(0.1, 6)
    expect(suggestCleanBacWater(5, 6000, insulin100)).toBeNull()
    expect(suggestCleanBacWater(0, 250, insulin100)).toBeNull()
  })

  it('classifies critical vs advisory warnings', () => {
    expect(classifyWarning("Over capacity: won't fit")).toBe('critical')
    expect(classifyWarning('Too small to measure: below')).toBe('critical')
    expect(classifyWarning('Dose exceeds vial contents: larger')).toBe('critical')
    expect(classifyWarning('Tiny: too small to measure (0 at nearest mark).')).toBe('critical')
    expect(classifyWarning('The nearest mark is 12% away from this dose.')).toBe('advisory')
  })

  it('trims and falls back blank compound names in stackLogRequest', () => {
    const blankNames: CompoundInput[] = [
      { name: '  Test E  ', concInput: '250', weeklyDoseInput: '250', vialMlInput: '10' },
      { name: '   ', concInput: '200', weeklyDoseInput: '200', vialMlInput: '10' },
    ]
    const req = stackLogRequest(ok(calculateStack(blankNames, luer3, twiceWeekly, '12')))
    expect(req.compound).toBe('Test E + Compound 2')
    expect(req.vialDraws?.map(([n]) => n)).toEqual(['Test E', 'Compound 2'])
  })

  it('rejects fractional or NaN primaryIndex in calculateBlend', () => {
    const peptides = [
      { name: 'BPC-157', mgInput: '5' },
      { name: 'TB-500', mgInput: '5' },
    ]
    expect(calculateBlend(peptides, '2', '250', 0.5, insulin100, 7).ok).toBe(false)
    expect(calculateBlend(peptides, '2', '250', Number.NaN, insulin100, 7).ok).toBe(false)
  })
})
