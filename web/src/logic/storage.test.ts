// Port of app/src/test/.../StorageAndTrackingTest.kt (preset names, reading saved data, JSON
// round trips, backup) plus the JSON round-trip tests from ScheduleTest.kt.
import backupFixture from '../../../fixtures/backup-v1.json?raw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { InjectionEntry, ReminderRecord, VialRecord } from './tracking'
import {
  KEYS,
  blendFrom,
  buildBackup,
  getRaw,
  injectionFrom,
  injectionTo,
  loadBlends,
  loadCycles,
  loadLog,
  loadPeptides,
  loadReminders,
  loadVials,
  parseBackupExportedAt,
  readBackup,
  reminderFrom,
  reminderTo,
  removeFirstByName,
  replaceAll,
  setRaw,
  summarizeBackup,
  upsertByName,
  vialFrom,
  vialTo,
} from './storage'

/** Minimal in-memory localStorage so the load* functions can be exercised under node. */
class MemoryStorage {
  private map = new Map<string, string>()
  getItem(k: string) { return this.map.has(k) ? this.map.get(k)! : null }
  setItem(k: string, v: string) { this.map.set(k, String(v)) }
  removeItem(k: string) { this.map.delete(k) }
  clear() { this.map.clear() }
}

beforeEach(() => {
  vi.stubGlobal('localStorage', new MemoryStorage())
})

const roundTrip = <T, J>(to: (t: T) => J, from: (o: Record<string, unknown>) => T, value: T): T =>
  from(JSON.parse(JSON.stringify(to(value))))

const reminderRecord = (
  id: string, label: string, frequencyLabel: string, startMillis: number, enabled: boolean,
  extra: Partial<ReminderRecord> = {},
): ReminderRecord => ({
  id, label, frequencyLabel, startMillis, enabled,
  doseAmount: '', doseUnit: 'mg', cycleWeeks: null, presetName: null, weekOffsets: [],
  ...extra,
})

const injection = (
  id: string, takenAtMillis: number, compound: string, doseAmount: string, doseUnit: string, site: string,
  extra: Partial<InjectionEntry> = {},
): InjectionEntry => ({
  id, takenAtMillis, compound, doseAmount, doseUnit, site,
  vialId: null, volumeMl: null, reminderId: null, stackDraws: [],
  ...extra,
})

const vialRecord = (
  id: string, name: string, totalMl: number, remainingMl: number, mixedAtMillis: number,
  extra: Partial<VialRecord> = {},
): VialRecord => ({
  id, name, totalMl, remainingMl, mixedAtMillis,
  discardAtMillis: null, plannedDrawMl: null, plannedFrequencyLabel: null,
  ...extra,
})

describe('preset names', () => {
  type P = { name: string; marker: number }
  const preset = (name: string, marker: number): P => ({ name, marker })
  const nameOf = (p: P) => p.name

  it('saving same name replaces instead of duplicating', () => {
    const first = upsertByName<P>([], nameOf, preset('Bulk', 1))
    const second = upsertByName(first, nameOf, preset('bulk', 2))
    expect(second).toHaveLength(1)
    expect(second[0].marker).toBe(2)
  })

  it('saving over legacy duplicates leaves one entry', () => {
    const legacy = [preset('Bulk', 1), preset('Cut', 2), preset('Bulk', 3)]
    const result = upsertByName(legacy, nameOf, preset('Bulk', 4))
    expect(result).toHaveLength(2)
    expect(result[0].marker).toBe(4)
    expect(result[1].name).toBe('Cut')
  })

  it('deleting removes only one legacy duplicate', () => {
    const legacy = [preset('Bulk', 1), preset('Bulk', 2)]
    const [updated, removed] = removeFirstByName(legacy, nameOf, 'Bulk')
    expect(updated).toHaveLength(1)
    expect(removed!.marker).toBe(1)
  })

  it('deleting missing name returns nothing', () => {
    const [, removed] = removeFirstByName<P>([], nameOf, 'Nope')
    expect(removed).toBeNull()
  })
})

describe('reading saved data', () => {
  it('one corrupt entry does not lose the others', () => {
    const good = '{"cycleName":"A","compounds":[]}'
    const bad = '{"compounds":[]}'
    setRaw(KEYS.savedCycles, `[${good},${bad},${good}]`)
    const loaded = loadCycles()
    expect(loaded.items).toHaveLength(2)
    expect(loaded.skipped).toBe(1)
  })

  it('corrupt list is counted rather than read as empty', () => {
    setRaw(KEYS.savedCycles, 'not json')
    expect(loadCycles().skipped).toBe(1)
    setRaw(KEYS.savedCycles, null)
    expect(loadCycles().skipped).toBe(0)
  })

  it('blend preset saved before this version still loads', () => {
    const legacy = JSON.parse(`{"presetName":"Old","bacWater":"3","vialVol":"3","targetDose":"500",
       "peptides":[{"name":"BPC-157","mg":"5"}]}`)
    const blend = blendFrom(legacy)
    expect(blend.presetName).toBe('Old')
    expect(blend.bacWater).toBe('3')
    expect(blend.primaryIndex).toBe(0)
    expect(blend.frequencyLabel).toBe('')
  })

  it('peptide preset saved before this version still loads', () => {
    setRaw(KEYS.savedPeptides, '{"Mine":{"name":"BPC-157","vial":"5","bac":"2","dose":"250"}}')
    const { items } = loadPeptides()
    expect(items).toHaveLength(1)
    expect(items[0].presetName).toBe('Mine')
    expect(items[0].syringeLabel).toBe('')
  })
})

describe('tracking records survive JSON', () => {
  it('injection entry', () => {
    const entry = injection('1', 1000, 'BPC-157', '250', 'mcg', 'Left delt', { vialId: 'v1', volumeMl: 0.1 })
    expect(roundTrip(injectionTo, injectionFrom, entry)).toEqual(entry)
  })

  it('injection entry without vial', () => {
    const restored = roundTrip(injectionTo, injectionFrom, injection('1', 1000, 'BPC-157', '250', 'mcg', 'Left delt'))
    expect(restored.vialId).toBeNull()
    expect(restored.volumeMl).toBeNull()
  })

  it('vial and reminder', () => {
    const vial = vialRecord('v', 'Test', 10.0, 7.5, 5, { discardAtMillis: 9 })
    expect(roundTrip(vialTo, vialFrom, vial)).toEqual(vial)
    const reminder = reminderRecord('r', 'Pin', 'Daily (ED)', 5, false)
    expect(roundTrip(reminderTo, reminderFrom, reminder)).toEqual(reminder)
  })

  // From ScheduleTest
  it('new reminder and entry fields', () => {
    const full = reminderRecord('r', 'Pin', 'Daily (ED)', 5, true, { doseAmount: '250', doseUnit: 'mcg', cycleWeeks: 12.0 })
    expect(roundTrip(reminderTo, reminderFrom, full)).toEqual(full)
    const linked = injection('1', 1, 'A', '1', 'mg', '', { reminderId: 'r' })
    expect(roundTrip(injectionTo, injectionFrom, linked)).toEqual(linked)
  })

  it('reminders saved before this version still load', () => {
    const loaded = reminderFrom(JSON.parse('{"id":"r","label":"Pin","frequencyLabel":"Daily (ED)","startMillis":5,"enabled":true}'))
    expect(loaded.doseAmount).toBe('')
    expect(loaded.cycleWeeks).toBeNull()
  })

  it('planned dose survives and old vials still load', () => {
    const vial = vialRecord('v', 'BPC-157', 2.0, 1.0, 0)
    const planned = { ...vial, plannedDrawMl: 0.5, plannedFrequencyLabel: 'Twice Weekly (2x/wk)' }
    expect(roundTrip(vialTo, vialFrom, planned)).toEqual(planned)
    expect(roundTrip(vialTo, vialFrom, vial).plannedDrawMl).toBeNull()
  })

  it('stack draws', () => {
    const entry = injection('1', 1, 'A + B', '1', 'mg', '', {
      stackDraws: [{ vialId: 'a', volumeMl: 0.6 }, { vialId: 'b', volumeMl: 0.5 }],
    })
    expect(roundTrip(injectionTo, injectionFrom, entry)).toEqual(entry)
  })

  it('preset link', () => {
    const linked = reminderRecord('r', 'Bulk', 'Twice Weekly (2x/wk)', 5, true, { presetName: 'Bulk' })
    expect(roundTrip(reminderTo, reminderFrom, linked)).toEqual(linked)
  })

  it('chosen days survive and old reminders still load', () => {
    const reminder = reminderRecord('r', 'Bulk', 'Twice Weekly (2x/wk)', 5, true, { weekOffsets: [0, 3] })
    expect(roundTrip(reminderTo, reminderFrom, reminder)).toEqual(reminder)
    const evenlySpaced = { ...reminder, weekOffsets: [] }
    expect(roundTrip(reminderTo, reminderFrom, evenlySpaced).weekOffsets).toEqual([])
  })
})

describe('backup', () => {
  it('round trips', () => {
    const values = { [KEYS.log]: '[{"id":"1"}]', [KEYS.vials]: '[]' }
    const read = readBackup(buildBackup(values, 123))
    expect(read).toEqual({ ok: true, values })
  })

  it('ignores unknown keys', () => {
    const read = readBackup(buildBackup({ [KEYS.log]: '[]', planted: '[]' }, 1))
    expect(read.ok).toBe(true)
    if (read.ok) expect(Object.keys(read.values)).toEqual([KEYS.log])
  })

  it('malformed backups are rejected', () => {
    expect(readBackup('not json').ok).toBe(false)
    expect(readBackup('{}').ok).toBe(false)
    expect(readBackup('{"format":0,"data":{"injection_log":"[]"}}').ok).toBe(false)
    expect(readBackup('{"format":-2,"data":{"injection_log":"[]"}}').ok).toBe(false)
    expect(readBackup('{"format":1.5,"data":{"injection_log":"[]"}}').ok).toBe(false)
    expect(readBackup('{"format":99,"data":{}}').ok).toBe(false)
    expect(readBackup('{"format":1,"data":{"other":"[]"}}').ok).toBe(false)
    expect(readBackup(`{"format":1,"data":{"${KEYS.log}":"not json"}}`).ok).toBe(false)
  })

  it('explicit JSON nulls on optional fields do not drop records', () => {
    const entry = injectionFrom(
      JSON.parse('{"id":"1","takenAt":1000,"compound":"Test","doseAmount":"100","doseUnit":"mg","site":"","vialId":null,"volumeMl":null,"reminderId":null}'),
    )
    expect(entry.vialId).toBeNull()
    expect(entry.volumeMl).toBeNull()
    expect(entry.reminderId).toBeNull()

    const vial = vialFrom(
      JSON.parse('{"id":"v1","name":"Test","totalMl":10,"remainingMl":9,"mixedAt":1000,"discardAt":null,"plannedDrawMl":null,"plannedFrequencyLabel":null}'),
    )
    expect(vial.discardAtMillis).toBeNull()
    expect(vial.plannedDrawMl).toBeNull()
    expect(vial.plannedFrequencyLabel).toBeNull()

    const reminder = reminderFrom(
      JSON.parse('{"id":"r1","label":"Test","frequencyLabel":"Daily (ED)","startMillis":1000,"enabled":true,"cycleWeeks":null,"presetName":null}'),
    )
    expect(reminder.cycleWeeks).toBeNull()
    expect(reminder.presetName).toBeNull()
  })

  it('shared cross-platform backup fixture restores cleanly', () => {
    const read = readBackup(backupFixture)
    expect(read.ok).toBe(true)
    if (!read.ok) return
    replaceAll(read.values)
    expect(loadCycles()).toMatchObject({ skipped: 0, items: [{ cycleName: 'Winter Bulk' }] })
    expect(loadBlends()).toMatchObject({ skipped: 0, items: [{ presetName: 'Wolverine' }] })
    expect(loadPeptides()).toMatchObject({ skipped: 0, items: [{ presetName: 'Recovery' }] })
    expect(loadLog()).toMatchObject({ skipped: 0, items: [{ id: 'e1', vialId: null, reminderId: 'r1' }] })
    expect(loadVials()).toMatchObject({ skipped: 0, items: [{ id: 'v1', discardAtMillis: null }] })
    expect(loadReminders()).toMatchObject({ skipped: 0, items: [{ id: 'r1', weekOffsets: [0, 3] }] })

    const exportedAt = parseBackupExportedAt(backupFixture)
    expect(exportedAt).toBeTypeOf('number')
    const summary = summarizeBackup(read.values, exportedAt)
    expect(summary).toMatchObject({ presets: 3, logEntries: 1, vials: 1, reminders: 1 })
  })

  it('rejects backups with mismatched JSON container types per key', () => {
    expect(readBackup(`{"format":1,"data":{"${KEYS.log}":"{}"}}`).ok).toBe(false)
    expect(readBackup(`{"format":1,"data":{"${KEYS.vials}":"{}"}}`).ok).toBe(false)
    expect(readBackup(`{"format":1,"data":{"${KEYS.activePeptide}":"[]"}}`).ok).toBe(false)
    expect(readBackup(`{"format":1,"data":{"${KEYS.savedPeptides}":"[]"}}`).ok).toBe(false)
    expect(readBackup(`{"format":1,"data":{"${KEYS.stackSettings}":"[]"}}`).ok).toBe(false)
  })

  it('quarantines unreadable preset payloads and reports replaceAll write failures', () => {
    setRaw(KEYS.savedCycles, 'not json')
    expect(loadCycles().skipped).toBe(1)
    expect(getRaw(`${KEYS.savedCycles}_unreadable`)).toBe('not json')

    setRaw(KEYS.savedPeptides, '[]')
    expect(loadPeptides().skipped).toBe(1)
    expect(getRaw(`${KEYS.savedPeptides}_unreadable`)).toBe('[]')

    expect(replaceAll({ [KEYS.log]: '[]' })).toBe(true)
    vi.stubGlobal('localStorage', {
      getItem: () => null,
      setItem: () => {
        throw new Error('QuotaExceededError')
      },
      removeItem: () => {
        throw new Error('QuotaExceededError')
      },
    })
    expect(replaceAll({ [KEYS.log]: '[]' })).toBe(false)
  })

  it('rejects empty or whitespace-only numeric strings in stored records', () => {
    expect(() =>
      injectionFrom({ id: 'e1', takenAt: '', compound: 'Test E', doseAmount: '100', doseUnit: 'mg', volumeMl: '   ' }),
    ).toThrow()
    expect(() =>
      vialFrom({ id: 'v1', name: 'Test E', totalMl: 10, remainingMl: '', mixedAt: '   ' }),
    ).toThrow()
  })

  it('normalizes fractional or NaN primaryIndex in blendFrom to 0', () => {
    const base = { presetName: 'B', bacWater: '2', targetDose: '250', peptides: [{ name: 'A', mg: '5' }] }
    expect(blendFrom({ ...base, primaryIndex: 0.5 }).primaryIndex).toBe(0)
    expect(blendFrom({ ...base, primaryIndex: Number.NaN }).primaryIndex).toBe(0)
    expect(blendFrom({ ...base, primaryIndex: 1 }).primaryIndex).toBe(1)
  })
})
