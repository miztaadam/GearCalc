// The web equivalents of StackViewModel, PeptideViewModel, BlendViewModel and TrackerViewModel.

import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import {
  DEFAULT_FREQUENCY,
  DEFAULT_SYRINGE,
  calculateBlend,
  calculatePeptide,
  calculateStack,
  frequencyFor,
  parsePositive,
  presetLogRequest,
  primaryIndexAfterRemoval,
  syringeFor,
  trimNumber,
  type CompoundDataDto,
  type FrequencyOption,
  type LogDoseRequest,
  type SavedBlendDto,
  type SavedCycleDto,
  type SavedPeptideDto,
  type SyringeOption,
} from './logic/dose'
import * as store from './logic/storage'
import {
  DOSE_UNITS,
  afterDraw,
  afterRestore,
  draws,
  firstReminderTime,
  forecastVial,
  matchVial,
  newId,
  reminderFrequency,
  sameReminder,
  syncedWith,
  type CycleStart,
  type InjectionEntry,
  type LogDraft,
  type ReminderRecord,
  type VialDraft,
  type VialRecord,
} from './logic/tracking'

export const PALETTE = [
  'var(--compound-0)',
  'var(--compound-1)',
  'var(--compound-2)',
  'var(--compound-3)',
  'var(--compound-4)',
]
export const colorAt = (i: number) => PALETTE[i % PALETTE.length]

type Undo = () => void
type StorageError = () => void

let keySeq = 0
const nextKey = () => `k-${++keySeq}`
const makeKeys = (count: number) => Array.from({ length: count }, nextKey)

// ────────────────────────────────────────────────
// Oil stack
// ────────────────────────────────────────────────

export function useStack(onStorageError?: StorageError) {
  const [init] = useState(() => {
    const settings = store.loadStackSettings()
    const loaded = store.loadCycles()
    const compounds = store.loadActiveStack() ?? [{ name: 'Testosterone E', conc: '250', dose: '300', vialMl: '10' }]
    return {
      compounds,
      keys: makeKeys(compounds.length),
      syringe: syringeFor(settings?.syringeLabel) ?? DEFAULT_SYRINGE,
      frequency: frequencyFor(settings?.frequencyLabel) ?? DEFAULT_FREQUENCY,
      weeks: settings?.lengthWeeks ?? '12',
      presets: loaded.items,
      unreadable: loaded.skipped,
    }
  })
  const [compounds, setCompoundsState] = useState<CompoundDataDto[]>(init.compounds)
  const [compoundKeys, setCompoundKeys] = useState<string[]>(init.keys)
  const [syringe, setSyringeState] = useState<SyringeOption>(init.syringe)
  const [frequency, setFrequencyState] = useState<FrequencyOption>(init.frequency)
  const [cycleWeeks, setCycleWeeksState] = useState(init.weeks)
  const [presets, setPresets] = useState<SavedCycleDto[]>(init.presets)
  const [unreadable, setUnreadable] = useState(init.unreadable)
  const [activePreset, setActivePreset] = useState<string | null>(null)

  const reportIfFailed = (ok: boolean) => {
    if (!ok) onStorageError?.()
  }

  const settingsRef = useRef({ syringe, frequency, cycleWeeks })
  useEffect(() => {
    settingsRef.current = { syringe, frequency, cycleWeeks }
  }, [syringe, frequency, cycleWeeks])
  const saveSettings = (s: Partial<typeof settingsRef.current>) => {
    const next = { ...settingsRef.current, ...s }
    reportIfFailed(
      store.saveStackSettings({
        syringeLabel: next.syringe.label,
        frequencyLabel: next.frequency.label,
        lengthWeeks: next.cycleWeeks,
      }),
    )
  }

  const setCompounds = (next: CompoundDataDto[], nextKeys?: string[], clearPreset = true) => {
    setCompoundsState(next)
    if (nextKeys) setCompoundKeys(nextKeys)
    if (clearPreset) setActivePreset(null)
    reportIfFailed(store.saveActiveStack(next))
  }

  const result = useMemo(
    () =>
      calculateStack(
        compounds.map((c) => ({ name: c.name, concInput: c.conc, weeklyDoseInput: c.dose, vialMlInput: c.vialMl })),
        syringe,
        frequency,
        cycleWeeks,
      ),
    [compounds, syringe, frequency, cycleWeeks],
  )

  const reload = () => {
    const settings = store.loadStackSettings()
    const nextCompounds = store.loadActiveStack() ?? [{ name: 'Testosterone E', conc: '250', dose: '300', vialMl: '10' }]
    setCompoundsState(nextCompounds)
    setCompoundKeys(makeKeys(nextCompounds.length))
    setSyringeState(syringeFor(settings?.syringeLabel) ?? DEFAULT_SYRINGE)
    setFrequencyState(frequencyFor(settings?.frequencyLabel) ?? DEFAULT_FREQUENCY)
    setCycleWeeksState(settings?.lengthWeeks ?? '12')
    const loaded = store.loadCycles()
    setPresets(loaded.items)
    setUnreadable(loaded.skipped)
    setActivePreset(null)
  }

  return {
    compounds,
    compoundKeys,
    syringe,
    frequency,
    cycleWeeks,
    presets,
    unreadable,
    activePreset,
    result,
    reload,
    updateCompound: (index: number, change: Partial<CompoundDataDto>) =>
      setCompounds(compounds.map((c, i) => (i === index ? { ...c, ...change } : c))),
    addCompound: () =>
      setCompounds(
        [...compounds, { name: `Compound ${compounds.length + 1}`, conc: '200', dose: '150', vialMl: '10' }],
        [...compoundKeys, nextKey()],
      ),
    removeCompound: (index: number) => {
      if (compounds.length > 1) {
        setCompounds(
          compounds.filter((_, i) => i !== index),
          compoundKeys.filter((_, i) => i !== index),
        )
      }
    },
    moveCompound: (index: number, delta: -1 | 1) => {
      const target = index + delta
      if (target < 0 || target >= compounds.length) return
      const nextCompounds = [...compounds]
      const nextKeys = [...compoundKeys]
      ;[nextCompounds[index], nextCompounds[target]] = [nextCompounds[target], nextCompounds[index]]
      ;[nextKeys[index], nextKeys[target]] = [nextKeys[target], nextKeys[index]]
      setCompounds(nextCompounds, nextKeys)
    },
    setSyringe: (s: SyringeOption) => {
      setSyringeState(s)
      setActivePreset(null)
      saveSettings({ syringe: s })
    },
    setFrequency: (f: FrequencyOption) => {
      setFrequencyState(f)
      setActivePreset(null)
      saveSettings({ frequency: f })
    },
    setCycleWeeks: (w: string) => {
      setCycleWeeksState(w)
      setActivePreset(null)
      saveSettings({ cycleWeeks: w })
    },
    savePreset: (rawName: string): boolean => {
      const name = rawName.trim()
      if (!name) return false
      const preset: SavedCycleDto = {
        cycleName: name,
        syringeLabel: syringe.label,
        frequencyLabel: frequency.label,
        lengthWeeks: cycleWeeks,
        compounds,
      }
      const next = store.upsertByName(presets, (p) => p.cycleName, preset)
      if (!store.saveCycles(next)) {
        onStorageError?.()
        return false
      }
      setPresets(next)
      setActivePreset(name)
      return true
    },
    loadPreset: (name: string) => {
      const preset = presets.find((p) => p.cycleName === name)
      if (!preset) return
      const loadedCompounds = preset.compounds.map((c) => ({ ...c }))
      setCompounds(loadedCompounds, makeKeys(loadedCompounds.length), false)
      const s = syringeFor(preset.syringeLabel) ?? syringe
      const f = frequencyFor(preset.frequencyLabel) ?? frequency
      const w = preset.lengthWeeks.trim() ? preset.lengthWeeks : cycleWeeks
      setSyringeState(s)
      setFrequencyState(f)
      setCycleWeeksState(w)
      setActivePreset(preset.cycleName)
      saveSettings({ syringe: s, frequency: f, cycleWeeks: w })
    },
    deletePreset: (name: string): Undo | null => {
      const [next, removed] = store.removeFirstByName(presets, (p) => p.cycleName, name)
      if (!removed) return null
      reportIfFailed(store.saveCycles(next))
      setPresets(next)
      if (activePreset === name) setActivePreset(null)
      let undone = false
      return () => {
        if (undone) return
        undone = true
        const current = store.loadCycles().items
        const restored = store.upsertByName(current, (p) => p.cycleName, removed)
        reportIfFailed(store.saveCycles(restored))
        setPresets(restored)
      }
    },
  }
}

// ────────────────────────────────────────────────
// Peptide
// ────────────────────────────────────────────────

const DEFAULT_PEPTIDE: SavedPeptideDto = {
  presetName: '',
  name: 'BPC-157',
  vial: '5',
  bac: '2.0',
  dose: '250',
  syringeLabel: DEFAULT_SYRINGE.label,
  frequencyLabel: DEFAULT_FREQUENCY.label,
}

export function usePeptide(onStorageError?: StorageError) {
  const [peptide, setPeptideState] = useState<SavedPeptideDto>(() => ({
    ...DEFAULT_PEPTIDE,
    ...(store.loadActivePeptide() ?? {}),
  }))
  const [loaded, setLoaded] = useState(() => store.loadPeptides())
  const [activePreset, setActivePreset] = useState<string | null>(null)
  const presets = loaded.items
  const syringe = syringeFor(peptide.syringeLabel) ?? DEFAULT_SYRINGE
  const frequency = frequencyFor(peptide.frequencyLabel) ?? DEFAULT_FREQUENCY

  const reportIfFailed = (ok: boolean) => {
    if (!ok) onStorageError?.()
  }

  const update = (change: Partial<SavedPeptideDto>, clearPreset = true) => {
    const next = { ...peptide, ...change, presetName: '' }
    setPeptideState(next)
    if (clearPreset) setActivePreset(null)
    reportIfFailed(store.saveActivePeptide(next))
  }

  const result = useMemo(
    () => calculatePeptide(peptide.vial, peptide.bac, peptide.dose, syringe, frequency.pinsPerWeek),
    [peptide, syringe, frequency],
  )

  return {
    peptide,
    syringe,
    frequency,
    result,
    presets,
    unreadable: loaded.skipped,
    activePreset,
    update: (change: Partial<SavedPeptideDto>) => update(change, true),
    reload: () => {
      setPeptideState({ ...DEFAULT_PEPTIDE, ...(store.loadActivePeptide() ?? {}) })
      setLoaded(store.loadPeptides())
      setActivePreset(null)
    },
    savePreset: (rawName: string): boolean => {
      const name = rawName.trim()
      if (!name) return false
      const preset = {
        ...peptide,
        presetName: name,
        syringeLabel: syringe.label,
        frequencyLabel: frequency.label,
      }
      const next = store.upsertByName(presets, (p) => p.presetName, preset)
      if (!store.savePeptides(next)) {
        onStorageError?.()
        return false
      }
      setLoaded({ items: next, skipped: loaded.skipped })
      setActivePreset(name)
      return true
    },
    loadPreset: (name: string) => {
      const preset = presets.find((p) => p.presetName === name)
      if (!preset) return
      update(
        {
          name: preset.name,
          vial: preset.vial,
          bac: preset.bac,
          dose: preset.dose,
          syringeLabel: syringeFor(preset.syringeLabel)?.label ?? peptide.syringeLabel,
          frequencyLabel: frequencyFor(preset.frequencyLabel)?.label ?? peptide.frequencyLabel,
        },
        false,
      )
      setActivePreset(preset.presetName)
    },
    deletePreset: (name: string): Undo | null => {
      const [next, removed] = store.removeFirstByName(presets, (p) => p.presetName, name)
      if (!removed) return null
      reportIfFailed(store.savePeptides(next))
      setLoaded({ items: next, skipped: loaded.skipped })
      if (activePreset === name) setActivePreset(null)
      let undone = false
      return () => {
        if (undone) return
        undone = true
        const current = store.loadPeptides()
        const restored = store.upsertByName(current.items, (p) => p.presetName, removed)
        reportIfFailed(store.savePeptides(restored))
        setLoaded({ items: restored, skipped: current.skipped })
      }
    },
  }
}

// ────────────────────────────────────────────────
// Blend
// ────────────────────────────────────────────────

const DEFAULT_BLEND: SavedBlendDto = {
  presetName: '',
  bacWater: '2.0',
  targetDose: '250',
  primaryIndex: 0,
  frequencyLabel: DEFAULT_FREQUENCY.label,
  syringeLabel: DEFAULT_SYRINGE.label,
  peptides: [
    { name: 'BPC-157', mg: '5' },
    { name: 'TB-500', mg: '5' },
  ],
}

function initialBlend(): SavedBlendDto {
  const active = store.loadActiveBlend()
  if (!active || active.peptides.length === 0) return DEFAULT_BLEND
  return {
    ...active,
    bacWater: active.bacWater.trim() ? active.bacWater : DEFAULT_BLEND.bacWater,
    targetDose: active.targetDose.trim() ? active.targetDose : DEFAULT_BLEND.targetDose,
    primaryIndex: Math.max(0, Math.min(active.primaryIndex, active.peptides.length - 1)),
  }
}

export function useBlend(onStorageError?: StorageError) {
  const [blend, setBlendState] = useState<SavedBlendDto>(initialBlend)
  const [peptideKeys, setPeptideKeys] = useState<string[]>(() => makeKeys(blend.peptides.length))
  const [loaded, setLoaded] = useState(() => store.loadBlends())
  const [activePreset, setActivePreset] = useState<string | null>(null)
  const presets = loaded.items
  const syringe = syringeFor(blend.syringeLabel) ?? DEFAULT_SYRINGE
  const frequency = frequencyFor(blend.frequencyLabel) ?? DEFAULT_FREQUENCY

  const reportIfFailed = (ok: boolean) => {
    if (!ok) onStorageError?.()
  }

  const update = (change: Partial<SavedBlendDto>, nextKeys?: string[], clearPreset = true) => {
    const next = { ...blend, ...change, presetName: '' }
    setBlendState(next)
    if (nextKeys) setPeptideKeys(nextKeys)
    if (clearPreset) setActivePreset(null)
    reportIfFailed(store.saveActiveBlend(next))
  }

  const result = useMemo(
    () =>
      calculateBlend(
        blend.peptides.map((p) => ({ name: p.name, mgInput: p.mg })),
        blend.bacWater,
        blend.targetDose,
        blend.primaryIndex,
        syringe,
        frequency.pinsPerWeek,
      ),
    [blend, syringe, frequency],
  )

  return {
    blend,
    peptideKeys,
    syringe,
    frequency,
    result,
    presets,
    unreadable: loaded.skipped,
    activePreset,
    update: (change: Partial<SavedBlendDto>) => update(change, undefined, true),
    reload: () => {
      const next = initialBlend()
      setBlendState(next)
      setPeptideKeys(makeKeys(next.peptides.length))
      setLoaded(store.loadBlends())
      setActivePreset(null)
    },
    updatePeptide: (index: number, change: Partial<{ name: string; mg: string }>) =>
      update({ peptides: blend.peptides.map((p, i) => (i === index ? { ...p, ...change } : p)) }),
    addPeptide: () =>
      update(
        { peptides: [...blend.peptides, { name: `Peptide ${blend.peptides.length + 1}`, mg: '5' }] },
        [...peptideKeys, nextKey()],
      ),
    /** Returns true if the removed peptide was the dose basis, which then falls back to the first one. */
    removePeptide: (index: number): boolean => {
      const nextPrimary = primaryIndexAfterRemoval(blend.primaryIndex, index)
      update(
        { peptides: blend.peptides.filter((_, i) => i !== index), primaryIndex: Math.max(0, nextPrimary) },
        peptideKeys.filter((_, i) => i !== index),
      )
      return nextPrimary < 0
    },
    savePreset: (rawName: string): boolean => {
      const name = rawName.trim()
      if (!name) return false
      const next = store.upsertByName(presets, (p) => p.presetName, {
        ...blend,
        presetName: name,
        syringeLabel: syringe.label,
        frequencyLabel: frequency.label,
      })
      if (!store.saveBlends(next)) {
        onStorageError?.()
        return false
      }
      setLoaded({ items: next, skipped: loaded.skipped })
      setActivePreset(name)
      return true
    },
    loadPreset: (name: string) => {
      const preset = presets.find((p) => p.presetName === name)
      if (!preset) return
      const loadedPeptides = preset.peptides.map((p) => ({ ...p }))
      update(
        {
          peptides: loadedPeptides,
          bacWater: preset.bacWater.trim() ? preset.bacWater : blend.bacWater,
          targetDose: preset.targetDose.trim() ? preset.targetDose : blend.targetDose,
          primaryIndex: Math.max(0, Math.min(preset.primaryIndex, preset.peptides.length - 1)),
          frequencyLabel: frequencyFor(preset.frequencyLabel)?.label ?? blend.frequencyLabel,
          syringeLabel: syringeFor(preset.syringeLabel)?.label ?? blend.syringeLabel,
        },
        makeKeys(loadedPeptides.length),
        false,
      )
      setActivePreset(preset.presetName)
    },
    deletePreset: (name: string): Undo | null => {
      const [next, removed] = store.removeFirstByName(presets, (p) => p.presetName, name)
      if (!removed) return null
      reportIfFailed(store.saveBlends(next))
      setLoaded({ items: next, skipped: loaded.skipped })
      if (activePreset === name) setActivePreset(null)
      let undone = false
      return () => {
        if (undone) return
        undone = true
        const current = store.loadBlends()
        const restored = store.upsertByName(current.items, (p) => p.presetName, removed)
        reportIfFailed(store.saveBlends(restored))
        setLoaded({ items: restored, skipped: current.skipped })
      }
    },
  }
}

// ────────────────────────────────────────────────
// Tracker: log, vials, reminders
// ────────────────────────────────────────────────

function loadTracker() {
  const log = store.loadLog()
  const vials = store.loadVials()
  const reminders = store.loadReminders()
  return {
    entries: [...log.items].sort((a, b) => b.takenAtMillis - a.takenAtMillis),
    vials: vials.items,
    reminders: reminders.items,
    unreadable: log.skipped + vials.skipped + reminders.skipped,
  }
}

export interface StartDraftArgs {
  compound?: string
  doseAmount?: string
  doseUnit?: string
  volumeMl?: number | null
  takenAtMillis?: number
  reminderId?: string | null
  vialName?: string
  vialDraws?: [string, number][]
}

export function useTracker(presets: SavedCycleDto[], onStorageError?: StorageError) {
  const [data, setData] = useState(loadTracker)
  const [draft, setDraft] = useState<LogDraft | null>(null)
  const [vialDraft, setVialDraft] = useState<VialDraft | null>(null)
  // Saves happen against the latest data even when several updates run in one event.
  const dataRef = useRef(data)
  const onStorageErrorRef = useRef(onStorageError)
  useEffect(() => {
    dataRef.current = data
    onStorageErrorRef.current = onStorageError
  }, [data, onStorageError])

  const commit = useCallback((change: Partial<typeof data>) => {
    const next = { ...dataRef.current, ...change }
    let ok = true
    if (change.entries) {
      next.entries = [...change.entries].sort((a, b) => b.takenAtMillis - a.takenAtMillis)
      if (!store.saveLog(next.entries)) ok = false
    }
    if (change.vials && !store.saveVials(next.vials)) ok = false
    if (change.reminders && !store.saveReminders(next.reminders)) ok = false
    if (!ok) onStorageErrorRef.current?.()
    dataRef.current = next
    setData(next)
  }, [])

  const updateVial = (id: string, change: (v: VialRecord) => VialRecord) =>
    commit({ vials: dataRef.current.vials.map((v) => (v.id === id ? change(v) : v)) })
  const applyVialChanges = (entry: InjectionEntry, change: (v: VialRecord, ml: number) => VialRecord) => {
    const entryDraws = draws(entry)
    if (entryDraws.length === 0) return
    const nextVials = dataRef.current.vials.map((v) => {
      let updated = v
      for (const d of entryDraws) {
        if (d.vialId === updated.id) updated = change(updated, d.volumeMl)
      }
      return updated
    })
    commit({ vials: nextVials })
  }
  const applyDraws = (entry: InjectionEntry) => applyVialChanges(entry, afterDraw)
  const restoreVolume = (entry: InjectionEntry) => applyVialChanges(entry, afterRestore)

  const presetFor = (r: ReminderRecord): SavedCycleDto | undefined =>
    r.presetName ? presets.find((p) => p.cycleName.toLowerCase() === r.presetName!.toLowerCase()) : undefined

  const logRequestFor = (r: ReminderRecord): LogDoseRequest | null => {
    const f = reminderFrequency(r)
    const preset = presetFor(r)
    return f && preset ? presetLogRequest(preset, f) : null
  }

  const startDraft = (a: StartDraftArgs = {}) => {
    const { vials, reminders } = dataRef.current
    const name = (a.compound ?? '').trim()
    const vialDraws = a.vialDraws ?? []
    setDraft({
      compound: name,
      doseAmount: a.doseAmount ?? '',
      doseUnit: a.doseUnit ?? DOSE_UNITS[0],
      volumeInput: a.volumeMl != null ? trimNumber(a.volumeMl) : '',
      takenAtMillis: a.takenAtMillis ?? Date.now(),
      site: null,
      vialId: vialDraws.length === 0 ? (matchVial(vials, a.vialName ?? name)?.id ?? null) : null,
      reminderId:
        a.reminderId ??
        reminders.find((r) => r.label.toLowerCase() === name.toLowerCase())?.id ??
        reminders.find((r) => logRequestFor(r)?.compound.toLowerCase() === name.toLowerCase())?.id ??
        null,
      editingId: null,
      stackDraws: vialDraws.flatMap(([label, ml]) => {
        const v = matchVial(vials, label)
        return v ? [{ vialId: v.id, volumeMl: ml }] : []
      }),
    })
  }

  const forecast = (vial: VialRecord, now = Date.now()) =>
    forecastVial(vial, dataRef.current.reminders, dataRef.current.entries, now)

  return {
    ...data,
    presetsForCycles: presets,
    draft,
    setDraft,
    vialDraft,
    setVialDraft,
    forecast,
    reload: () => {
      const next = loadTracker()
      dataRef.current = next
      setData(next)
    },
    startDraft,
    /** Logging a past dose keeps its scheduled time, so it lands on the right day. */
    startDraftForReminder: (reminderId: string, atMillis?: number) => {
      const r = dataRef.current.reminders.find((it) => it.id === reminderId)
      if (!r) return
      const takenAtMillis = Math.min(atMillis ?? Infinity, Date.now())
      const request = logRequestFor(r)
      if (request) {
        startDraft({ ...request, takenAtMillis, reminderId: r.id, vialName: request.compound })
      } else {
        startDraft({
          compound: r.label,
          doseAmount: r.doseAmount,
          doseUnit: r.doseUnit,
          takenAtMillis,
          reminderId: r.id,
        })
      }
    },
    /** Keeps linked reminders matching their presets. A deleted preset leaves its reminder as it was. */
    syncPresets: (updated: SavedCycleDto[]) => {
      const current = dataRef.current.reminders
      let changed = false
      const synced = current.map((r) => {
        const preset = r.presetName
          ? updated.find((p) => p.cycleName.toLowerCase() === r.presetName!.toLowerCase())
          : undefined
        if (!preset) return r
        const next = syncedWith(r, preset)
        if (!sameReminder(next, r)) changed = true
        return next
      })
      if (changed) commit({ reminders: synced })
    },
    startCycle: (preset: SavedCycleDto, start: CycleStart) => {
      const reminder = syncedWith(
        {
          id: newId(),
          label: preset.cycleName,
          frequencyLabel: preset.frequencyLabel,
          startMillis: start.startMillis,
          enabled: true,
          doseAmount: '',
          doseUnit: DOSE_UNITS[0],
          weekOffsets: start.weekOffsets,
        },
        preset,
      )
      commit({ reminders: [...dataRef.current.reminders, reminder] })
    },
    startEditing: (entry: InjectionEntry) =>
      setDraft({
        compound: entry.compound,
        doseAmount: entry.doseAmount,
        doseUnit: entry.doseUnit,
        volumeInput: entry.volumeMl != null ? trimNumber(entry.volumeMl) : '',
        takenAtMillis: entry.takenAtMillis,
        site: entry.site,
        vialId: entry.vialId ?? null,
        reminderId: entry.reminderId ?? null,
        editingId: entry.id,
        stackDraws: entry.stackDraws ?? [],
      }),
    /** Returns the vial the dose came from, if logging it left that vial running low. */
    saveDraft: (site: string): VialRecord | null => {
      if (!draft) return null
      const editing = dataRef.current.entries.find((e) => e.id === draft.editingId)
      if (editing) restoreVolume(editing)
      const volume = parsePositive(draft.volumeInput)
      const derivedVolumeMl =
        draft.stackDraws.length > 0
          ? draft.stackDraws.reduce((sum, d) => sum + d.volumeMl, 0)
          : volume.ok
            ? volume.value
            : null
      const entry: InjectionEntry = {
        id: editing?.id ?? newId(),
        takenAtMillis: draft.takenAtMillis,
        compound: draft.compound.trim(),
        doseAmount: draft.doseAmount,
        doseUnit: draft.doseUnit,
        site,
        vialId: draft.vialId,
        volumeMl: derivedVolumeMl,
        reminderId: draft.reminderId,
        stackDraws: draft.stackDraws,
      }
      commit({ entries: [...dataRef.current.entries.filter((e) => e.id !== entry.id), entry] })
      applyDraws(entry)
      setDraft(null)
      const used = draws(entry).flatMap((d) => dataRef.current.vials.filter((v) => v.id === d.vialId))
      return used.find((v) => forecast(v)?.isLow) ?? null
    },
    deleteEntry: (entry: InjectionEntry): Undo => {
      commit({ entries: dataRef.current.entries.filter((e) => e.id !== entry.id) })
      restoreVolume(entry)
      let undone = false
      return () => {
        if (undone) return
        undone = true
        commit({ entries: [...dataRef.current.entries.filter((e) => e.id !== entry.id), entry] })
        applyDraws(entry)
      }
    },
    newVial: (name: string, totalMl: number, mixedAtMillis: number, plannedDrawMl: number | null, frequencyLabel: string): VialRecord => ({
      id: newId(),
      name: name.trim(),
      totalMl,
      remainingMl: totalMl,
      mixedAtMillis,
      plannedDrawMl,
      plannedFrequencyLabel: frequencyLabel,
    }),
    addVial: (vial: VialRecord) => commit({ vials: [...dataRef.current.vials, vial] }),
    updateVialRecord: (vial: VialRecord) =>
      commit({ vials: dataRef.current.vials.map((v) => (v.id === vial.id ? vial : v)) }),
    recordDraw: (vial: VialRecord, ml: number): Undo => {
      const prevRemaining = vial.remainingMl
      updateVial(vial.id, (v) => afterDraw(v, ml))
      let undone = false
      return () => {
        if (undone) return
        undone = true
        updateVial(vial.id, (v) => ({ ...v, remainingMl: Math.min(v.totalMl, prevRemaining) }))
      }
    },
    deleteVial: (vial: VialRecord): Undo => {
      commit({ vials: dataRef.current.vials.filter((v) => v.id !== vial.id) })
      let undone = false
      return () => {
        if (undone) return
        undone = true
        commit({ vials: [...dataRef.current.vials.filter((v) => v.id !== vial.id), vial] })
      }
    },
    addReminder: (
      label: string,
      frequency: FrequencyOption,
      startDayMillis: number,
      hour: number,
      minute: number,
      doseAmount: string,
      doseUnit: string,
      cycleWeeks: number | null,
      startOverride?: CycleStart,
    ) =>
      commit({
        reminders: [
          ...dataRef.current.reminders,
          {
            id: newId(),
            label: label.trim(),
            frequencyLabel: frequency.label,
            startMillis: startOverride ? startOverride.startMillis : firstReminderTime(startDayMillis, hour, minute, Date.now()),
            enabled: true,
            doseAmount,
            doseUnit,
            cycleWeeks,
            weekOffsets: startOverride ? startOverride.weekOffsets : [],
          },
        ],
      }),
    updateReminder: (r: ReminderRecord) =>
      commit({ reminders: dataRef.current.reminders.map((it) => (it.id === r.id ? r : it)) }),
    setReminderEnabled: (r: ReminderRecord, enabled: boolean) =>
      commit({ reminders: dataRef.current.reminders.map((it) => (it.id === r.id ? { ...it, enabled } : it)) }),
    deleteReminder: (r: ReminderRecord): Undo => {
      commit({ reminders: dataRef.current.reminders.filter((it) => it.id !== r.id) })
      let undone = false
      return () => {
        if (undone) return
        undone = true
        commit({ reminders: [...dataRef.current.reminders.filter((it) => it.id !== r.id), r] })
      }
    },
  }
}

export type Tracker = ReturnType<typeof useTracker>
export type Stack = ReturnType<typeof useStack>
export type Peptide = ReturnType<typeof usePeptide>
export type Blend = ReturnType<typeof useBlend>
