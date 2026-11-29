// Port of app/src/test/.../ScheduleTest.kt plus the tracking (non-JSON) parts of StorageAndTrackingTest.kt.
// Kotlin passed an explicit UTC TimeZone; the TS functions use the local zone, so dates here are built
// with new Date(y, m, d, h) in whatever TZ the test script sets (Europe/London).
import { describe, expect, it } from 'vitest'
import {
  FREQUENCY_OPTIONS,
  addDays,
  nextOccurrence,
  occurrenceAt,
  presetLogRequest,
  trimNumber,
  type SavedCycleDto,
} from './dose'
import {
  afterDraw,
  afterRestore,
  cycleProgress,
  cycleStart,
  draws,
  entryMatches,
  firstReminderTime,
  fixedWeekdayCount,
  forecastVial,
  isPastDiscard,
  matchVial,
  monthWeeks,
  pairedWeekday,
  reminderForVial,
  scheduledDoses,
  syncedWith,
  totalDoses,
  withDate,
  withTime,
  type InjectionEntry,
  type ReminderRecord,
  type VialRecord,
} from './tracking'

const daily = 'Daily (ED)'
const twiceWeekly = 'Twice Weekly (2x/wk)'

// JS weekdays: 0=Sun..6=Sat. Months are 0-based (2 = March).
const SUNDAY = 0
const MONDAY = 1
const TUESDAY = 2
const WEDNESDAY = 3
const THURSDAY = 4
const SATURDAY = 6

const at = (day: number, hour = 9): number => new Date(2026, 2, day, hour, 0).getTime()

/** Kotlin data-class constructor with the same defaults. */
const reminderRecord = (
  id: string,
  label: string,
  frequencyLabel: string,
  startMillis: number,
  enabled: boolean,
  extra: Partial<ReminderRecord> = {},
): ReminderRecord => ({
  id,
  label,
  frequencyLabel,
  startMillis,
  enabled,
  doseAmount: '',
  doseUnit: 'mg',
  cycleWeeks: null,
  presetName: null,
  weekOffsets: [],
  ...extra,
})

const injection = (
  id: string,
  takenAtMillis: number,
  compound: string,
  doseAmount: string,
  doseUnit: string,
  site: string,
  extra: Partial<InjectionEntry> = {},
): InjectionEntry => ({
  id,
  takenAtMillis,
  compound,
  doseAmount,
  doseUnit,
  site,
  vialId: null,
  volumeMl: null,
  reminderId: null,
  stackDraws: [],
  ...extra,
})

const vialRecord = (
  id: string,
  name: string,
  totalMl: number,
  remainingMl: number,
  mixedAtMillis: number,
  extra: Partial<VialRecord> = {},
): VialRecord => ({
  id,
  name,
  totalMl,
  remainingMl,
  mixedAtMillis,
  discardAtMillis: null,
  plannedDrawMl: null,
  plannedFrequencyLabel: null,
  ...extra,
})

const reminder = (frequency = daily, cycleWeeks: number | null = null) =>
  reminderRecord('r', 'BPC-157', frequency, at(1), true, { cycleWeeks })

const entry = (takenAt: number, compound = 'BPC-157', reminderId: string | null = null) =>
  injection(String(takenAt), takenAt, compound, '250', 'mcg', '', { reminderId })

const statuses = (r: ReminderRecord, entries: InjectionEntry[], now: number) =>
  scheduledDoses(r, entries, at(1, 0), at(6, 0), now).map((d) => d.status)

describe('test environment', () => {
  it('runs in a zone with daylight saving in late March (Europe/London)', () => {
    expect(new Date(2026, 2, 1).getTimezoneOffset()).toBe(0)
    expect(new Date(2026, 2, 30).getTimezoneOffset()).toBe(-60)
  })
})

describe('scheduled doses', () => {
  it('statuses follow the log and today', () => {
    expect(statuses(reminder(), [entry(at(1)), entry(at(3))], at(4, 12))).toEqual([
      'TAKEN', 'MISSED', 'TAKEN', 'DUE', 'UPCOMING',
    ])
  })

  it('early dose on the same day counts as taken', () => {
    expect(statuses(reminder(), [entry(at(1, 7))], at(1, 8))[0]).toBe('TAKEN')
  })

  it('late dose before the next one is not missed', () => {
    // Twice weekly doses fall on days 1 and 4, so day 3 still counts for the first.
    const result = scheduledDoses(reminder(twiceWeekly), [entry(at(3))], at(1, 0), at(2, 0), at(5))
    expect(result).toHaveLength(1)
    expect(result[0].status).toBe('TAKEN')
  })

  it('dose stays due until the next one starts', () => {
    const result = scheduledDoses(reminder(twiceWeekly), [], at(1, 0), at(2, 0), at(3))
    expect(result).toHaveLength(1)
    expect(result[0].status).toBe('DUE')
  })

  it('linked entry matches even with a different name', () => {
    expect(entryMatches(entry(at(1), 'A + B', 'r'), reminder())).toBe(true)
    expect(entryMatches(entry(at(1), 'Other'), reminder())).toBe(false)
  })

  it('schedule stops at the end of the cycle', () => {
    const oneWeek = reminder(daily, 1.0)
    expect(totalDoses(oneWeek)).toBe(7)
    expect(scheduledDoses(oneWeek, [], at(1, 0), at(30, 0), at(1))).toHaveLength(7)
  })

  it('no reminders fire after the cycle ends', () => {
    expect(nextOccurrence(at(1), 7.0, at(20), 7)).toBeNull()
    expect(nextOccurrence(at(1), 7.0, at(6, 12), 7)).toBe(at(7))
  })

  it('cycle progress counts taken and missed', () => {
    const progress = cycleProgress(reminder(daily, 1.0), [entry(at(1)), entry(at(3))], at(4, 12))
    expect(progress).toEqual({ taken: 2, missed: 1, total: 7 })
    expect(cycleProgress(reminder(), [], at(4))).toBeNull()
  })
})

describe('dates', () => {
  it('month grid starts on the right weekday', () => {
    // March 2026 starts on a Sunday.
    const sundayFirst = monthWeeks(2026, 2, SUNDAY)
    expect(sundayFirst[0][0]).toBe(1)
    const mondayFirst = monthWeeks(2026, 2, MONDAY)
    expect(mondayFirst[0][6]).toBe(1)
    expect(mondayFirst[0][5]).toBeNull()
    expect(mondayFirst.every((w) => w.length === 7)).toBe(true)
    expect(mondayFirst.flat().filter((d) => d !== null)).toHaveLength(31)
  })

  it('changing the date keeps the time', () => {
    expect(withDate(at(1, 21), at(5, 3))).toBe(at(5, 21))
    expect(withTime(at(1, 3), 21, 0)).toBe(at(1, 21))
  })

  it('start time already passed today moves to tomorrow', () => {
    expect(firstReminderTime(at(1, 0), 9, 0, at(1, 12))).toBe(at(2))
    expect(firstReminderTime(at(1, 0), 15, 0, at(1, 12))).toBe(at(1, 15))
    expect(firstReminderTime(at(5, 0), 9, 0, at(1, 12))).toBe(at(5))
  })
})

describe('vial forecast', () => {
  const vial = vialRecord('v', 'BPC-157', 2.0, 1.0, 0)
  const draw = (ml: number, takenAt = at(1)) =>
    injection(String(ml), takenAt, 'BPC-157', '250', 'mcg', '', { vialId: 'v', volumeMl: ml })

  it('no forecast before the first logged draw', () => {
    expect(forecastVial(vial, [], [], at(1))).toBeNull()
  })

  it('forecast without a schedule has no date', () => {
    const forecast = forecastVial(vial, [], [draw(0.1)], at(1))!
    expect(forecast.dosesLeft).toBe(10)
    expect(forecast.runOutMillis).toBeNull()
    expect(forecast.isLow).toBe(false)
  })

  it('forecast uses the schedule', () => {
    expect(forecastVial(vial, [reminder()], [draw(0.1)], at(1))!.runOutMillis).toBe(at(11))
  })

  it('low stock within a week or two doses', () => {
    const fewDoses = { ...vial, remainingMl: 0.2 }
    expect(forecastVial(fewDoses, [], [draw(0.1)], at(1))!.isLow).toBe(true)
    const thisWeek = { ...vial, remainingMl: 0.6 }
    expect(forecastVial(thisWeek, [reminder()], [draw(0.1)], at(1))!.isLow).toBe(true)
  })

  it('paused reminders do not drive the forecast', () => {
    const paused = { ...reminder(), enabled: false }
    expect(reminderForVial(vial, [paused], [])).toBeNull()
  })

  it('discard date before run-out is flagged', () => {
    const discarding = { ...vial, discardAtMillis: at(5) }
    const forecast = forecastVial(discarding, [reminder()], [draw(0.1)], at(1))
    expect(forecast).not.toBeNull()
    expect(forecast!.discardComesFirst).toBe(true)
  })

  it('planned dose gives a forecast before anything is logged', () => {
    const planned = vialRecord('v', 'Deca', 10.0, 10.0, 0, { plannedDrawMl: 0.5, plannedFrequencyLabel: twiceWeekly })
    const forecast = forecastVial(planned, [], [], at(1))!
    expect(forecast.dosesLeft).toBe(20)
    expect(forecast.weeksLeft!).toBeCloseTo(10.0, 9)
    expect(forecast.runOutMillis).toBe(addDays(at(1), 70))
  })

  it('logged draws and reminders override the plan', () => {
    const planned = { ...vial, plannedDrawMl: 0.5, plannedFrequencyLabel: twiceWeekly }
    const forecast = forecastVial(planned, [reminder()], [draw(0.1)], at(1))!
    expect(forecast.dosesLeft).toBe(10)
    expect(forecast.weeksLeft!).toBeCloseTo(10.0 / 7.0, 9)
  })

  it('planned dose without a schedule has no duration', () => {
    const forecast = forecastVial({ ...vial, plannedDrawMl: 0.1 }, [], [], at(1))!
    expect(forecast.dosesLeft).toBe(10)
    expect(forecast.weeksLeft).toBeNull()
  })

  it("stack draws count towards each vial's forecast", () => {
    const stackEntry = injection('1', at(1), 'A + B', '250', 'mg', '', {
      volumeMl: 1.1,
      stackDraws: [{ vialId: 'v', volumeMl: 0.1 }, { vialId: 'other', volumeMl: 1.0 }],
    })
    expect(forecastVial(vial, [], [stackEntry], at(1))!.dosesLeft).toBe(10)
  })

  it('entry draws cover every source', () => {
    expect(draws(draw(0.1))).toEqual([{ vialId: 'v', volumeMl: 0.1 }])
    expect(draws(entry(at(1)))).toEqual([])
    expect(draws({ ...entry(at(1)), vialId: 'v' })).toEqual([])
  })

  it('matching prefers the newest vial with some left', () => {
    const old = vialRecord('old', 'BPC-157', 2.0, 1.0, 0)
    const newer = vialRecord('new', 'bpc-157', 2.0, 2.0, 1)
    const empty = vialRecord('empty', 'BPC-157', 2.0, 0.0, 2)
    expect(matchVial([old, newer, empty], ' BPC-157 ')?.id).toBe('new')
    expect(matchVial([empty], 'BPC-157')?.id).toBe('empty')
    expect(matchVial([old], 'Other')).toBeNull()
  })

  // From StorageAndTrackingTest
  it('vial volume stays within bounds', () => {
    const v = vialRecord('v', 'Test', 10.0, 1.0, 0)
    expect(afterDraw(v, 2.0).remainingMl).toBe(0)
    expect(afterRestore(v, 50.0).remainingMl).toBe(10)
  })

  it('discard date is checked', () => {
    const v = vialRecord('v', 'Test', 10.0, 1.0, 0, { discardAtMillis: 100 })
    expect(isPastDiscard(v, 99)).toBe(false)
    expect(isPastDiscard(v, 100)).toBe(true)
    expect(isPastDiscard({ ...v, discardAtMillis: null }, Number.MAX_SAFE_INTEGER)).toBe(false)
  })
})

describe('preset-linked reminders', () => {
  const bulkPreset: SavedCycleDto = {
    cycleName: 'Bulk',
    syringeLabel: '',
    frequencyLabel: twiceWeekly,
    lengthWeeks: '12',
    compounds: [
      { name: 'Testosterone E', conc: '250', dose: '300', vialMl: '10' },
      { name: 'Deca', conc: '300', dose: '300', vialMl: '10' },
    ],
  }

  it('takes the schedule and dose from the preset', () => {
    const linked = syncedWith(reminderRecord('r', '', '', at(1), true), bulkPreset)
    expect(linked.frequencyLabel).toBe(twiceWeekly)
    expect(linked.cycleWeeks).toBe(12.0)
    expect(linked.doseAmount).toBe('300')
    expect(linked.presetName).toBe('Bulk')
    expect(totalDoses(linked)).toBe(24)
  })

  it('cycle from preset places every injection on the calendar', () => {
    const linked = syncedWith(reminderRecord('r', '', '', at(1), true), bulkPreset)
    const doses = scheduledDoses(linked, [], -Infinity, Infinity, at(1))
    expect(doses).toHaveLength(24)
    expect(doses[doses.length - 1].atMillis).toBe(addDays(at(1), 80))
  })

  it('editing the preset updates the linked reminder', () => {
    const linked = syncedWith(reminderRecord('r', '', '', at(1), true), bulkPreset)
    const updated = syncedWith(linked, { ...bulkPreset, frequencyLabel: daily, lengthWeeks: '2' })
    expect(updated.frequencyLabel).toBe(daily)
    expect(totalDoses(updated)).toBe(14)
    expect(updated.startMillis).toBe(at(1))
  })

  it('preset without a schedule leaves the reminder alone', () => {
    const linked = reminderRecord('r', 'Bulk', twiceWeekly, at(1), true, { presetName: 'Bulk' })
    expect(syncedWith(linked, { ...bulkPreset, frequencyLabel: '' })).toEqual(linked)
  })

  it('preset log request draws from each compound', () => {
    const request = presetLogRequest(bulkPreset, FREQUENCY_OPTIONS[1])!
    expect(request.compound).toBe('Testosterone E + Deca')
    expect(request.volumeMl).toBeCloseTo(1.1, 9)
    expect(request.vialDraws!.map((d) => d[0])).toEqual(['Testosterone E', 'Deca'])
    expect(request.vialDraws![0][1]).toBeCloseTo(0.6, 9)
  })

  it("changing the preset's frequency drops chosen days that no longer fit", () => {
    const linked = syncedWith(reminderRecord('r', '', '', at(2), true, { weekOffsets: [0, 3] }), bulkPreset)
    expect(linked.weekOffsets).toEqual([0, 3])
    const dailyLinked = syncedWith(linked, { ...bulkPreset, frequencyLabel: daily })
    expect(dailyLinked.weekOffsets).toEqual([])
  })
})

describe('chosen weekdays', () => {
  // March 2026 starts on a Sunday, so the 2nd is a Monday and the 5th a Thursday.
  it('first day autofills three days later', () => {
    expect(pairedWeekday(MONDAY)).toBe(THURSDAY)
    expect(pairedWeekday(SUNDAY)).toBe(WEDNESDAY)
    expect(pairedWeekday(SATURDAY)).toBe(TUESDAY)
  })

  it('cycle starts on the first chosen day from the start date', () => {
    const start = cycleStart(at(2, 0), 9, 0, [MONDAY, THURSDAY], at(1))
    expect(start.startMillis).toBe(at(2))
    expect(start.weekOffsets).toEqual([0, 3])

    const midWeek = cycleStart(at(4, 0), 9, 0, [MONDAY, THURSDAY], at(1))
    expect(midWeek.startMillis).toBe(at(5))
    expect(midWeek.weekOffsets).toEqual([0, 4])
  })

  it('time already passed today moves to the next chosen day', () => {
    expect(cycleStart(at(2, 0), 9, 0, [MONDAY, THURSDAY], at(2, 12)).startMillis).toBe(at(5))
  })

  it('chosen days repeat every week', () => {
    const r = reminderRecord('r', 'Bulk', twiceWeekly, at(2), true, { cycleWeeks: 2.0, weekOffsets: [0, 3] })
    const doses = scheduledDoses(r, [], at(1, 0), at(31, 0), at(1))
    expect(doses.map((d) => d.atMillis)).toEqual([at(2), at(5), at(9), at(12)])
  })

  it('second day earlier in the week still spaces correctly', () => {
    const start = cycleStart(at(4, 0), 9, 0, [SATURDAY, MONDAY], at(1))
    expect(start.startMillis).toBe(at(7))
    expect(start.weekOffsets).toEqual([0, 2])
    const days = [0, 1, 2, 3].map((i) => occurrenceAt(start.startMillis, 2.0, i, start.weekOffsets))
    expect(days).toEqual([at(7), at(9), at(14), at(16)])
  })

  it('reminders follow chosen days and stop at the end', () => {
    const offsets = [0, 3]
    expect(nextOccurrence(at(2), 2.0, at(3), 4, offsets)).toBe(at(5))
    expect(nextOccurrence(at(2), 2.0, at(12), 4, offsets)).toBeNull()
  })

  it('only once and twice weekly use fixed days', () => {
    expect(FREQUENCY_OPTIONS.map(fixedWeekdayCount)).toEqual([1, 2, 0, 0, 0])
  })
})

describe('formatting', () => {
  it('trimmed numbers drop only trailing zeros', () => {
    expect(trimNumber(150.0)).toBe('150')
    expect(trimNumber(0.125)).toBe('0.125')
    expect(trimNumber(1.5)).toBe('1.5')
  })
})

describe('vial forecast edge cases', () => {
  it('averages only the 5 most recent draws when more than 5 exist', () => {
    const vial = vialRecord('v1', 'Test E', 10, 5, at(1), { plannedDrawMl: 0.5, plannedFrequencyLabel: twiceWeekly })
    // 5 recent draws of 0.5 mL + 1 older outlier draw of 5.0 mL (entries are newest-first)
    const entries = [
      injection('6', at(6), 'Test E', '125', 'mg', 'Left glute', { vialId: 'v1', volumeMl: 0.5 }),
      injection('5', at(5), 'Test E', '125', 'mg', 'Right glute', { vialId: 'v1', volumeMl: 0.5 }),
      injection('4', at(4), 'Test E', '125', 'mg', 'Left delt', { vialId: 'v1', volumeMl: 0.5 }),
      injection('3', at(3), 'Test E', '125', 'mg', 'Right delt', { vialId: 'v1', volumeMl: 0.5 }),
      injection('2', at(2), 'Test E', '125', 'mg', 'Left quad', { vialId: 'v1', volumeMl: 0.5 }),
      injection('1', at(1), 'Test E', '1250', 'mg', 'Right quad', { vialId: 'v1', volumeMl: 5.0 }),
    ]
    const f = forecastVial(vial, [], entries, at(7))
    expect(f?.dosesLeft).toBe(10)
  })

  it('links reminder to vial via logged entry reminderId when names differ', () => {
    const vial = vialRecord('v1', 'Testosterone Enanthate', 10, 6, at(1), { plannedDrawMl: 0.6 })
    const reminder = reminderRecord('r1', 'Winter Bulk', daily, at(1), true)
    const entries = [
      injection('e1', at(2), 'Winter Bulk', '150', 'mg', 'Left glute', { vialId: 'v1', volumeMl: 0.6, reminderId: 'r1' }),
    ]
    const f = forecastVial(vial, [reminder], entries, at(3))
    expect(f?.dosesLeft).toBe(10)
    // Daily schedule -> 10 doses / 7 pins per week
    expect(f?.weeksLeft).toBeCloseTo(10 / 7, 6)
  })

  it('returns null when planned or logged draw volume is zero or negative', () => {
    const zeroPlanned = vialRecord('v1', 'Test E', 10, 5, at(1), { plannedDrawMl: 0, plannedFrequencyLabel: twiceWeekly })
    expect(forecastVial(zeroPlanned, [], [], at(2))).toBeNull()

    const negPlanned = vialRecord('v2', 'Test E', 10, 5, at(1), { plannedDrawMl: -0.5, plannedFrequencyLabel: twiceWeekly })
    expect(forecastVial(negPlanned, [], [], at(2))).toBeNull()

    const zeroLogged = [injection('e1', at(2), 'Test E', '100', 'mg', 'Left glute', { vialId: 'v3', volumeMl: 0 })]
    const v3 = vialRecord('v3', 'Test E', 10, 5, at(1), { plannedDrawMl: 0.5, plannedFrequencyLabel: twiceWeekly })
    expect(forecastVial(v3, [], zeroLogged, at(3))).toBeNull()
  })
})
