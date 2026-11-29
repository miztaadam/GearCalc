import { useRef, useState, type CSSProperties } from 'react'
import {
  DEFAULT_FREQUENCY,
  DEFAULT_SYRINGE,
  EPSILON,
  FREQUENCY_OPTIONS,
  addDays,
  fieldError,
  fixed,
  formatDoseCount,
  frequencyFor,
  occurrenceAt,
  parsePositive,
  positiveOrNull,
  suggestNextSite,
  trimNumber,
  type SavedCycleDto,
} from '../logic/dose'
import {
  DOSE_STATUSES,
  DOSE_UNITS,
  INJECTION_SITES,
  cycleStart,
  draws,
  fixedWeekdayCount,
  isPastDiscard,
  monthWeeks,
  pairedWeekday,
  scheduledDoses,
  startOfDay,
  syncedWith,
  totalDoses,
  withDate,
  withTime,
  type CycleStart,
  type DoseStatus,
  type ReminderRecord,
  type ScheduledDose,
  type VialDraft,
  type VialForecast,
  type VialRecord,
} from '../logic/tracking'
import { colorAt, type Tracker } from '../state'
import {
  AnimatedNumber,
  DateField,
  DecimalField,
  EmptyState,
  Icon,
  IconButton,
  SectionCard,
  Segmented,
  Select,
  Sheet,
  Switch,
  SyringeGraphic,
  TextField,
  TimeField,
  VialGraphic,
  WarningText,
  formatDate,
  formatTime,
  useMessages,
} from '../ui'

export type LogSection = 'HISTORY' | 'CALENDAR' | 'REMINDERS'
const SECTIONS: { value: LogSection; label: string }[] = [
  { value: 'HISTORY', label: 'History' },
  { value: 'CALENDAR', label: 'Calendar' },
  { value: 'REMINDERS', label: 'Reminders' },
]

const FIRST_DAY_OF_WEEK = (() => {
  try {
    // Intl.Locale weekInfo: 1=Mon..7=Sun
    const loc = new Intl.Locale(navigator.language) as Intl.Locale & {
      weekInfo?: { firstDay: number }
      getWeekInfo?: () => { firstDay: number }
    }
    const info = loc.getWeekInfo?.() ?? loc.weekInfo
    if (info) return info.firstDay % 7
  } catch {
    /* fall through */
  }
  return 0
})()

const weekdayFormat = new Intl.DateTimeFormat(undefined, { weekday: 'short' })
const monthTitleFormat = new Intl.DateTimeFormat(undefined, { month: 'long', year: 'numeric' })
const dayTitleFormat = new Intl.DateTimeFormat(undefined, { weekday: 'long', month: 'short', day: 'numeric' })

const weekdayShort = (weekday: number) => weekdayFormat.format(new Date(2026, 0, 4 + weekday))

const orderedWeekdays = Array.from({ length: 7 }, (_, i) => (FIRST_DAY_OF_WEEK + i) % 7)

export const AddButton = ({ label, onClick }: { label: string; onClick: () => void }) => (
  <button className="fab" onClick={onClick}>
    <Icon name="add" /> {label}
  </button>
)

// ────────────────────────────────────────────────
// Log Screen
// ────────────────────────────────────────────────

export function LogScreen({
  vm,
  section,
  onSectionChange,
}: {
  vm: Tracker
  section: LogSection
  onSectionChange: (s: LogSection) => void
}) {
  const [cycleOpen, setCycleOpen] = useState(false)
  const [reminderOpen, setReminderOpen] = useState(false)
  const [sectionDir, setSectionDir] = useState(0)

  const handleSectionChange = (next: LogSection) => {
    if (next === section) return
    const order = SECTIONS.map((s) => s.value)
    setSectionDir(Math.sign(order.indexOf(next) - order.indexOf(section)))
    onSectionChange(next)
  }

  return (
    <div className={`screen ${sectionDir > 0 ? 'slide-right' : sectionDir < 0 ? 'slide-left' : ''}`}>
      <Segmented label="Log section" options={SECTIONS} value={section} onChange={handleSectionChange} />
      {section !== 'HISTORY' && (
        <button className="btn outlined full" onClick={() => setCycleOpen(true)}>
          <Icon name="add" size={18} /> Start Cycle from Preset
        </button>
      )}
      {vm.unreadable > 0 && <WarningText>{vm.unreadable} saved record(s) couldn't be read and were skipped.</WarningText>}

      {section === 'HISTORY' && <HistoryList vm={vm} />}
      {section === 'CALENDAR' && <DoseCalendar vm={vm} />}
      {section === 'REMINDERS' && <ReminderList vm={vm} />}

      {section === 'REMINDERS' ? (
        <AddButton label="Add Reminder" onClick={() => setReminderOpen(true)} />
      ) : (
        <AddButton label="Log Dose" onClick={() => vm.startDraft()} />
      )}

      {vm.draft && <LogEntrySheet vm={vm} />}
      {cycleOpen && <CycleSheet vm={vm} onClose={() => setCycleOpen(false)} />}
      {reminderOpen && <ReminderSheet vm={vm} onClose={() => setReminderOpen(false)} />}
    </div>
  )
}

function HistoryList({ vm }: { vm: Tracker }) {
  const messages = useMessages()
  if (vm.entries.length === 0)
    return (
      <EmptyState art={<SyringeGraphic syringe={DEFAULT_SYRINGE} segments={[]} />} title="No injections logged yet">
        <p className="muted">Log one here, or tap Log Dose on a calculator result and the details come prefilled.</p>
      </EmptyState>
    )

  const byDay = new Map<number, typeof vm.entries>()
  for (const e of vm.entries) {
    const day = startOfDay(e.takenAtMillis)
    byDay.set(day, [...(byDay.get(day) ?? []), e])
  }
  const today = startOfDay(Date.now())
  const dayLabel = (day: number) => (day === today ? 'Today' : day === addDays(today, -1) ? 'Yesterday' : formatDate(day))

  return (
    <div className="history section-in">
      {[...byDay.entries()].map(([day, entries]) => (
        <section key={day} className="day-group">
          <h3 className="day-head">{dayLabel(day)}</h3>
          <ul className="list timeline">
            {entries.map((entry) => (
              <li key={entry.id} className="list-item timeline-item">
                <span className="timeline-time">{formatTime(entry.takenAtMillis)}</span>
                <button className="list-main" onClick={() => vm.startEditing(entry)}>
                  <span className="list-title">{entry.compound}</span>
                  <span className="list-sub">
                    <span className="dose-tag">
                      {entry.doseAmount} {entry.doseUnit}
                    </span>
                    {entry.site}
                  </span>
                </button>
                <IconButton
                  icon="delete"
                  label={`Delete ${entry.compound} entry`}
                  onClick={() => messages.offerUndo('Entry deleted', vm.deleteEntry(entry))}
                />
              </li>
            ))}
          </ul>
        </section>
      ))}
    </div>
  )
}

// ────────────────────────────────────────────────
// Log Entry Sheet
// ────────────────────────────────────────────────

function LogEntrySheet({ vm }: { vm: Tracker }) {
  const messages = useMessages()
  const draft = vm.draft!
  const set = (change: Partial<typeof draft>) => vm.setDraft({ ...draft, ...change })

  const selectedVial = vm.vials.find((v) => v.id === draft.vialId) ?? null
  const selectedReminder = vm.reminders.find((r) => r.id === draft.reminderId) ?? null
  const suggestedSite = suggestNextSite(INJECTION_SITES, vm.entries.map((e) => e.site))
  const site = draft.site ?? suggestedSite ?? INJECTION_SITES[0]
  const volumeMl = positiveOrNull(draft.volumeInput)
  const isFuture = draft.takenAtMillis > Date.now()
  const hasValidVolume = (draft.volumeInput.trim() === '' && selectedVial === null) || volumeMl !== null
  const canSave = draft.compound.trim() !== '' && fieldError(draft.doseAmount) === null && hasValidVolume && !isFuture
  const editing = vm.entries.find((e) => e.id === draft.editingId)
  const taken = new Date(draft.takenAtMillis)

  return (
    <Sheet title={draft.editingId ? 'Edit Injection' : 'Log Injection'} onClose={() => vm.setDraft(null)}>
      <form
        className="stack"
        onSubmit={(e) => {
          e.preventDefault()
          if (!canSave) return
          const low = vm.saveDraft(site)
          if (low) messages.show(`${low.name} is running low`)
        }}
      >
        {vm.reminders.length > 0 && (
          <Select
            label="Scheduled Dose (optional)"
            value={selectedReminder}
            options={[null, ...vm.reminders]}
            optionLabel={(r) => r?.label ?? 'None'}
            onChange={(r) => set({ reminderId: r?.id ?? null })}
          />
        )}
        {draft.stackDraws.length > 0 ? (
          <div className="stack gap4">
            <span className="label-text">Draws from</span>
            {draft.stackDraws.map((d) => {
              const vial = vm.vials.find((v) => v.id === d.vialId)
              if (!vial) return null
              const already = (editing ? draws(editing) : [])
                .filter((x) => x.vialId === vial.id)
                .reduce((s, x) => s + x.volumeMl, 0)
              return (
                <div key={d.vialId}>
                  <p>
                    {vial.name}: {trimNumber(d.volumeMl)} mL
                  </p>
                  {d.volumeMl > vial.remainingMl + already + EPSILON && (
                    <WarningText>This is more than {vial.name} has left on record.</WarningText>
                  )}
                </div>
              )
            })}
          </div>
        ) : (
          vm.vials.length > 0 && (
            <Select
              label="From Vial (optional)"
              value={selectedVial}
              options={[null, ...vm.vials]}
              optionLabel={(v) => v?.name ?? 'None'}
              onChange={(v) => set({ vialId: v?.id ?? null, compound: draft.compound.trim() ? draft.compound : (v?.name ?? '') })}
            />
          )
        )}
        <TextField label="Compound" value={draft.compound} onChange={(compound) => set({ compound })} />
        <div className="row gap10">
          <DecimalField label="Dose" value={draft.doseAmount} onChange={(doseAmount) => set({ doseAmount })} className="w1" flagEmpty={false} showError />
          <Select label="Unit" value={draft.doseUnit} options={DOSE_UNITS} optionLabel={(u) => u} onChange={(doseUnit) => set({ doseUnit })} className="w1" />
        </div>
        <DecimalField
          label={selectedVial ? 'Volume Drawn (mL)' : 'Volume (mL, optional)'}
          value={draft.volumeInput}
          onChange={(volumeInput) => set({ volumeInput })}
          flagEmpty={false}
          showError
        />
        {selectedVial && (
          <>
            {volumeMl !== null &&
              volumeMl >
                selectedVial.remainingMl + (editing?.vialId === selectedVial.id ? (editing.volumeMl ?? 0) : 0) + EPSILON && (
                <WarningText>This is more than the vial has left on record.</WarningText>
              )}
            {isPastDiscard(selectedVial, draft.takenAtMillis) && <WarningText>This vial is past the discard date you set.</WarningText>}
          </>
        )}
        <div className="row gap10">
          <DateField
            label="Date"
            value={draft.takenAtMillis}
            onChange={(day) => set({ takenAtMillis: withDate(draft.takenAtMillis, day) })}
            className="w1"
          />
          <TimeField
            label="Time"
            hour={taken.getHours()}
            minute={taken.getMinutes()}
            onChange={(h, m) => set({ takenAtMillis: withTime(draft.takenAtMillis, h, m) })}
            className="w1"
          />
        </div>
        {isFuture && <WarningText>That time is in the future.</WarningText>}
        <Select label="Site" value={site} options={INJECTION_SITES} optionLabel={(s) => s} onChange={(s) => set({ site: s })} />
        {suggestedSite && !draft.editingId && <p className="muted tiny">Least recently used: {suggestedSite}</p>}
        <button type="submit" className="btn filled full" disabled={!canSave}>
          {draft.editingId ? 'Save Changes' : 'Log Injection'}
        </button>
      </form>
    </Sheet>
  )
}

// ────────────────────────────────────────────────
// Reminders
// ────────────────────────────────────────────────

/** Browser notifications only fire while the page is open, so ask but don't promise. */
function askForNotifications(show: (m: string) => void) {
  if (!('Notification' in window)) return
  if (Notification.permission === 'default') {
    Notification.requestPermission().then((p) => {
      if (p !== 'granted') show("Notifications are off, so reminders won't pop up.")
    })
  }
}

function cycleSummary(preset: SavedCycleDto, start: CycleStart): string | null {
  const frequency = frequencyFor(preset.frequencyLabel)
  if (!frequency) return null
  const reminder = syncedWith(
    {
      id: '',
      label: preset.cycleName,
      frequencyLabel: frequency.label,
      startMillis: start.startMillis,
      enabled: true,
      doseAmount: '',
      doseUnit: 'mg',
      weekOffsets: start.weekOffsets,
    },
    preset,
  )
  const first = `First on ${formatDate(start.startMillis)}`
  const total = totalDoses(reminder)
  if (total === null) return `${first}  •  no end date`
  if (total < 1) return null
  const last = occurrenceAt(start.startMillis, frequency.pinsPerWeek, total - 1, start.weekOffsets)
  return `${first}  •  ${total} injections  •  last on ${formatDate(last)}`
}

const weekdayNames = (r: ReminderRecord) =>
  r.weekOffsets.map((o) => weekdayShort(new Date(addDays(r.startMillis, o)).getDay())).join(', ')

function WeekdayPicker({
  label,
  selected,
  onSelect,
  unavailable,
}: {
  label: string
  selected: number
  onSelect: (w: number) => void
  unavailable?: number
}) {
  const refs = useRef<(HTMLButtonElement | null)[]>([])
  const move = (fromIdx: number, step: number) => {
    for (let offset = 1; offset <= orderedWeekdays.length; offset++) {
      const nextIdx = (fromIdx + step * offset + orderedWeekdays.length) % orderedWeekdays.length
      const day = orderedWeekdays[nextIdx]
      if (day !== unavailable) {
        onSelect(day)
        refs.current[nextIdx]?.focus()
        return
      }
    }
  }
  return (
    <div className="stack gap4">
      <span className="label-text">{label}</span>
      <div className="weekdays" role="radiogroup" aria-label={label}>
        {orderedWeekdays.map((w, i) => (
          <button
            key={w}
            ref={(el) => {
              refs.current[i] = el
            }}
            type="button"
            role="radio"
            tabIndex={w === selected ? 0 : -1}
            aria-checked={w === selected}
            disabled={w === unavailable}
            className={w === selected ? 'selected' : ''}
            onClick={() => onSelect(w)}
            onKeyDown={(e) => {
              if (e.key === 'ArrowRight' || e.key === 'ArrowDown') {
                e.preventDefault()
                move(i, 1)
              } else if (e.key === 'ArrowLeft' || e.key === 'ArrowUp') {
                e.preventDefault()
                move(i, -1)
              }
            }}
          >
            {weekdayShort(w)}
          </button>
        ))}
      </div>
    </div>
  )
}

function CycleSheet({ vm, onClose }: { vm: Tracker; onClose: () => void }) {
  const messages = useMessages()
  const [presetName, setPresetName] = useState<string | null>(vm.presetsForCycles[0]?.cycleName ?? null)
  const [startDay, setStartDay] = useState(() => Date.now())
  const [firstWeekday, setFirstWeekday] = useState(() => new Date().getDay())
  const [secondWeekday, setSecondWeekday] = useState(() => pairedWeekday(new Date().getDay()))
  const [hour, setHour] = useState(9)
  const [minute, setMinute] = useState(0)

  const preset = vm.presetsForCycles.find((p) => p.cycleName === presetName) ?? null
  const frequency = frequencyFor(preset?.frequencyLabel)
  const weekdayCount = frequency ? fixedWeekdayCount(frequency) : 0
  const start = cycleStart(startDay, hour, minute, [firstWeekday, secondWeekday].slice(0, weekdayCount), Date.now())
  const summary = preset ? cycleSummary(preset, start) : null
  const alreadyRunning = vm.reminders.some(
    (r) => r.enabled && presetName != null && r.presetName?.toLowerCase() === presetName.toLowerCase(),
  )

  return (
    <Sheet title="Start Cycle from Preset" onClose={onClose}>
      {vm.presetsForCycles.length === 0 ? (
        <p className="muted">Save an Oil Stack preset first, then start it here.</p>
      ) : (
        <div className="stack">
          <Select
            label="Oil Stack Preset"
            value={preset}
            options={vm.presetsForCycles}
            optionLabel={(p) => p?.cycleName ?? 'Choose a preset'}
            onChange={(p) => setPresetName(p?.cycleName ?? null)}
          />
          {weekdayCount > 0 && (
            <WeekdayPicker
              label={weekdayCount > 1 ? 'First Injection Day' : 'Injection Day'}
              selected={firstWeekday}
              onSelect={(w) => {
                setFirstWeekday(w)
                setSecondWeekday(pairedWeekday(w))
              }}
            />
          )}
          {weekdayCount > 1 && (
            <WeekdayPicker label="Second Injection Day" selected={secondWeekday} onSelect={setSecondWeekday} unavailable={firstWeekday} />
          )}
          {frequency && weekdayCount === 0 && (
            <p className="muted small">{frequency.shortLabel} moves across the week, so the days follow your start date.</p>
          )}
          <div className="row gap10">
            <DateField label={weekdayCount > 0 ? 'From' : 'Starts'} value={startDay} onChange={setStartDay} className="w1" />
            <TimeField
              label="Time"
              hour={hour}
              minute={minute}
              onChange={(h, m) => {
                setHour(h)
                setMinute(m)
              }}
              className="w07"
            />
          </div>
          {summary ? (
            <p className="accent strong">{summary}</p>
          ) : (
            preset && <WarningText>Save this preset again so it has a schedule and length.</WarningText>
          )}
          {alreadyRunning && <WarningText>This preset already has a cycle running.</WarningText>}
          <button
            className="btn filled full"
            disabled={!summary}
            onClick={() => {
              if (preset) vm.startCycle(preset, start)
              askForNotifications(messages.show)
              onClose()
            }}
          >
            Start Cycle
          </button>
        </div>
      )}
    </Sheet>
  )
}

function ReminderList({ vm }: { vm: Tracker }) {
  const messages = useMessages()
  if (vm.reminders.length === 0)
    return (
      <EmptyState art={<Icon name="bell" size={44} />} title="No reminders yet">
        <p className="muted">Add one, or start a cycle from a saved Oil Stack preset, and the calendar fills in.</p>
      </EmptyState>
    )
  return (
    <ul className="list card list-card section-in">
      {vm.reminders.map((r) => (
        <li key={r.id} className="list-item">
          <div className="list-main static">
            <span className="list-title">{r.label}</span>
            <span className="list-sub">
              {[
                r.weekOffsets.length ? weekdayNames(r) : r.frequencyLabel,
                `at ${formatTime(r.startMillis)}`,
                `Starts ${formatDate(r.startMillis)}`,
                r.doseAmount.trim() ? `${r.doseAmount} ${r.doseUnit}` : null,
                r.cycleWeeks != null ? `${trimNumber(r.cycleWeeks)} wks` : null,
              ]
                .filter(Boolean)
                .join('  •  ')}
            </span>
          </div>
          <Switch checked={r.enabled} label={`${r.label} reminder on`} onChange={(on) => vm.setReminderEnabled(r, on)} />
          <IconButton
            icon="delete"
            label={`Delete ${r.label} reminder`}
            onClick={() => messages.offerUndo('Reminder deleted', vm.deleteReminder(r))}
          />
        </li>
      ))}
    </ul>
  )
}

function ReminderSheet({ vm, onClose }: { vm: Tracker; onClose: () => void }) {
  const messages = useMessages()
  const [label, setLabel] = useState('')
  const [frequency, setFrequency] = useState(DEFAULT_FREQUENCY)
  const [startDay, setStartDay] = useState(() => Date.now())
  const [hour, setHour] = useState(9)
  const [minute, setMinute] = useState(0)
  const [doseAmount, setDoseAmount] = useState('')
  const [doseUnit, setDoseUnit] = useState(DOSE_UNITS[0])
  const [weeks, setWeeks] = useState('')

  const canAdd =
    label.trim() !== '' &&
    (doseAmount.trim() === '' || fieldError(doseAmount) === null) &&
    (weeks.trim() === '' || fieldError(weeks) === null)

  return (
    <Sheet title="Add Reminder" onClose={onClose}>
      <form
        className="stack"
        onSubmit={(e) => {
          e.preventDefault()
          if (!canAdd) return
          const w = parsePositive(weeks)
          vm.addReminder(label, frequency, startDay, hour, minute, doseAmount, doseUnit, w.ok ? w.value : null)
          askForNotifications(messages.show)
          onClose()
        }}
      >
        <TextField label="Compound" value={label} onChange={setLabel} autoFocus />
        <Select label="Schedule" value={frequency} options={FREQUENCY_OPTIONS} optionLabel={(f) => f.label} onChange={setFrequency} />
        <div className="row gap10">
          <DateField label="Starts" value={startDay} onChange={setStartDay} className="w1" />
          <TimeField
            label="Time"
            hour={hour}
            minute={minute}
            onChange={(h, m) => {
              setHour(h)
              setMinute(m)
            }}
            className="w07"
          />
        </div>
        <div className="row gap10">
          <DecimalField label="Dose (optional)" value={doseAmount} onChange={setDoseAmount} className="w1" flagEmpty={false} showError />
          <Select label="Unit" value={doseUnit} options={DOSE_UNITS} optionLabel={(u) => u} onChange={setDoseUnit} className="w1" />
        </div>
        <DecimalField label="Cycle Length (wks, optional)" value={weeks} onChange={setWeeks} flagEmpty={false} showError />
        <button type="submit" className="btn filled full" disabled={!canAdd}>
          Add Reminder
        </button>
      </form>
    </Sheet>
  )
}

// ────────────────────────────────────────────────
// Calendar
// ────────────────────────────────────────────────

const OVERDUE_LOOKBACK_DAYS = 8
const STATUS_LABEL: Record<DoseStatus, string> = { TAKEN: 'Taken', DUE: 'Due', MISSED: 'Missed', UPCOMING: 'Upcoming' }
const STATUS_COLOR: Record<DoseStatus, string> = {
  TAKEN: 'var(--taken)',
  DUE: 'var(--due)',
  MISSED: 'var(--error)',
  UPCOMING: 'var(--on-surface-variant)',
}

const StatusDot = ({ status, size, color }: { status?: DoseStatus; size: number; color?: string }) => (
  <span className="dot" style={{ width: size, height: size, background: color ?? STATUS_COLOR[status!] }} />
)

function DoseRow({ dose, onLog }: { dose: ScheduledDose; onLog?: () => void }) {
  return (
    <div className="row center gap8">
      <StatusDot status={dose.status} size={10} />
      <div className="grow">
        <div className="strong">{dose.label}</div>
        <div className="muted tiny">
          {STATUS_LABEL[dose.status]} • {formatDate(dose.atMillis)}, {formatTime(dose.atMillis)}
        </div>
      </div>
      {onLog && (
        <button className="btn text" onClick={onLog}>
          Log
        </button>
      )}
    </div>
  )
}

function DoseCalendar({ vm }: { vm: Tracker }) {
  const now = Date.now()
  const today = startOfDay(now)
  const [monthOffset, setMonthOffsetState] = useState(0)
  const [monthDirection, setMonthDirection] = useState(0)
  const [selectedDay, setSelectedDay] = useState(today)
  const setMonthOffset = (next: number) => {
    setMonthDirection(Math.sign(next - monthOffset))
    setMonthOffsetState(next)
  }

  const reminders = vm.reminders.filter((r) => r.enabled)
  const entries = vm.entries
  const base = new Date(today)
  const month = new Date(base.getFullYear(), base.getMonth() + monthOffset, 1)
  const monthStart = month.getTime()
  const monthEnd = new Date(month.getFullYear(), month.getMonth() + 1, 1).getTime()

  const dosesByDay = new Map<number, ScheduledDose[]>()
  for (const d of reminders.flatMap((r) => scheduledDoses(r, entries, monthStart, monthEnd, now))) {
    const day = startOfDay(d.atMillis)
    dosesByDay.set(day, [...(dosesByDay.get(day) ?? []), d])
  }
  const entriesByDay = new Map<number, typeof entries>()
  for (const e of entries) {
    const day = startOfDay(e.takenAtMillis)
    entriesByDay.set(day, [...(entriesByDay.get(day) ?? []), e])
  }
  const dueNow = reminders
    .flatMap((r) => scheduledDoses(r, entries, addDays(today, -OVERDUE_LOOKBACK_DAYS), addDays(today, 1), now))
    .filter((d) => d.status === 'DUE')
  const cycles = reminders.flatMap((r) => {
    const total = totalDoses(r)
    if (total === null) return []
    const doses = scheduledDoses(r, entries, -Infinity, Infinity, now)
    const p = {
      taken: doses.filter((d) => d.status === 'TAKEN').length,
      missed: doses.filter((d) => d.status === 'MISSED').length,
      total,
    }
    return [{ r, p, doses }]
  })
  const weeks = monthWeeks(month.getFullYear(), month.getMonth(), FIRST_DAY_OF_WEEK)
  const dayDoses = dosesByDay.get(selectedDay) ?? []
  const dayEntries = entriesByDay.get(selectedDay) ?? []

  return (
    <div className="stack gap14 pad-bottom section-in">
      {reminders.length === 0 && <p className="muted">Add a reminder to see scheduled doses here.</p>}

      {dueNow.length > 0 && (
        <SectionCard title="Due now" className="due-card">
          {dueNow.map((d) => (
            <DoseRow key={`${d.reminderId}-${d.atMillis}`} dose={d} onLog={() => vm.startDraftForReminder(d.reminderId)} />
          ))}
        </SectionCard>
      )}

      {cycles.length > 0 && (
        <SectionCard title="Cycle progress">
          {cycles.map(({ r, p, doses }) => (
            <div key={r.id} className="stack gap6">
              <div className="row center between">
                <span className="strong">{r.label}</span>
                <span className="cycle-count">
                  <b>{p.taken}</b> of {p.total} doses{p.missed > 0 ? `, ${p.missed} missed` : ''}
                </span>
              </div>
              {doses.length > 0 && doses.length <= 120 ? (
                <div className="dose-track" role="img" aria-label={`${r.label}: ${p.taken} of ${p.total} doses taken`}>
                  {doses.map((d, i) => (
                    <span key={i} className={`pip ${d.status.toLowerCase()}`} style={{ '--i': i } as CSSProperties} />
                  ))}
                </div>
              ) : (
                <progress value={p.total > 0 ? p.taken / p.total : 0} max={1} aria-label={`${r.label} progress`} />
              )}
            </div>
          ))}
        </SectionCard>
      )}

      <SectionCard title="Calendar">
        <div className="row center between">
          <IconButton icon="left" label="Previous month" onClick={() => setMonthOffset(monthOffset - 1)} />
          <h3 className="month-title">{monthTitleFormat.format(month)}</h3>
          <IconButton icon="right" label="Next month" onClick={() => setMonthOffset(monthOffset + 1)} />
        </div>
        <div
          className={`month-grid ${monthDirection > 0 ? 'from-right' : monthDirection < 0 ? 'from-left' : ''}`}
          role="grid"
          key={monthOffset}
        >
          {orderedWeekdays.map((w) => (
            <div key={w} className="weekday-head" role="columnheader">
              {weekdayShort(w)}
            </div>
          ))}
          {weeks.flat().map((dayOfMonth, i) => {
            if (dayOfMonth === null) return <div key={i} />
            const day = new Date(month.getFullYear(), month.getMonth(), dayOfMonth).getTime()
            const statuses = [...new Set((dosesByDay.get(day) ?? []).map((d) => d.status))]
            const hasEntry = entriesByDay.has(day)
            const showLogged = hasEntry && !statuses.includes('TAKEN')
            const summary = [String(dayOfMonth), ...statuses.map((s) => STATUS_LABEL[s]), ...(showLogged ? ['Logged'] : [])].join(', ')
            return (
              <button
                key={i}
                role="gridcell"
                aria-label={summary}
                aria-selected={day === selectedDay}
                className={`day ${day === today ? 'today' : ''} ${day === selectedDay ? 'selected' : ''}`}
                onClick={() => setSelectedDay(day)}
              >
                <span className="day-num">{dayOfMonth}</span>
                <span className="day-dots">
                  {statuses.map((s) => (
                    <StatusDot key={s} status={s} size={5} />
                  ))}
                  {showLogged && <StatusDot size={5} color="var(--primary)" />}
                </span>
              </button>
            )
          })}
        </div>
        <div className="legend">
          {DOSE_STATUSES.map((s) => (
            <span key={s} className="row center gap4">
              <StatusDot status={s} size={8} />
              <span className="muted tiny">{STATUS_LABEL[s]}</span>
            </span>
          ))}
        </div>
      </SectionCard>

      <SectionCard title={dayTitleFormat.format(selectedDay)}>
        {dayDoses.length === 0 && dayEntries.length === 0 && <p className="muted">Nothing scheduled or logged.</p>}
        {dayDoses.map((d) => (
          <DoseRow
            key={`${d.reminderId}-${d.atMillis}`}
            dose={d}
            onLog={d.status === 'DUE' || d.status === 'MISSED' ? () => vm.startDraftForReminder(d.reminderId, d.atMillis) : undefined}
          />
        ))}
        {dayEntries.map((e) => (
          <button key={e.id} className="day-entry" onClick={() => vm.startEditing(e)}>
            <span className="timeline-time">{formatTime(e.takenAtMillis)}</span>
            <span className="grow">{e.compound}</span>
            <span className="dose-tag">
              {e.doseAmount} {e.doseUnit}
            </span>
          </button>
        ))}
      </SectionCard>
    </div>
  )
}

// ────────────────────────────────────────────────
// Vials
// ────────────────────────────────────────────────

const vialDurationSummary = (f: VialForecast) =>
  [
    `About ${formatDoseCount(f.dosesLeft)} left`,
    f.weeksLeft != null ? `lasts ~${fixed(f.weeksLeft, 1)} wks` : null,
    f.runOutMillis != null ? `runs out around ${formatDate(f.runOutMillis)}` : null,
  ]
    .filter(Boolean)
    .join(', ')

export function VialsScreen({ vm }: { vm: Tracker }) {
  const messages = useMessages()
  return (
    <div className="screen">
      {vm.vials.length === 0 ? (
        <EmptyState art={<VialGraphic fraction={0} color="" empty />} title="No vials tracked yet">
          <p className="muted">Add one here, or tap Add to Vials on a calculator result and the volume comes prefilled.</p>
        </EmptyState>
      ) : (
        <div className="vials-grid pad-bottom">
          {vm.vials.map((v, i) => (
            <VialCard
              key={v.id}
              color={colorAt(i)}
              vial={v}
              forecast={vm.forecast(v)}
              onDraw={(ml) => vm.recordDraw(v, ml)}
              onRemove={() => messages.offerUndo(`${v.name} removed`, vm.deleteVial(v))}
            />
          ))}
        </div>
      )}
      <AddButton
        label="Add Vial"
        onClick={() => vm.setVialDraft({ name: '', totalMlInput: '', drawMlInput: '', frequencyLabel: DEFAULT_FREQUENCY.label })}
      />
      {vm.vialDraft && <VialSheet vm={vm} draft={vm.vialDraft} onClose={() => vm.setVialDraft(null)} />}
    </div>
  )
}

function VialSheet({ vm, draft, onClose }: { vm: Tracker; draft: VialDraft; onClose: () => void }) {
  const [name, setName] = useState(draft.name)
  const [totalMlInput, setTotal] = useState(draft.totalMlInput)
  const [drawMlInput, setDraw] = useState(draft.drawMlInput)
  const [frequencyLabel, setFrequencyLabel] = useState(draft.frequencyLabel)
  const [mixedAt, setMixedAt] = useState(() => Date.now())
  const [discardInput, setDiscardInput] = useState('')

  const totalMl = positiveOrNull(totalMlInput)
  const drawMl = positiveOrNull(drawMlInput)
  const discardDays = positiveOrNull(discardInput)
  const vial =
    totalMl !== null
      ? {
          ...vm.newVial(name, totalMl, mixedAt, drawMl, frequencyLabel),
          discardAtMillis: discardDays !== null ? addDays(startOfDay(mixedAt), Math.round(discardDays)) : null,
        }
      : null
  const forecast = vial ? vm.forecast(vial) : null
  const canAdd =
    name.trim() !== '' && vial !== null && (drawMlInput.trim() === '' || drawMl !== null) && (discardInput.trim() === '' || discardDays !== null)

  return (
    <Sheet title="Add Vial" onClose={onClose}>
      <form
        className="stack"
        onSubmit={(e) => {
          e.preventDefault()
          if (!canAdd || !vial) return
          vm.addVial(vial)
          onClose()
        }}
      >
        <TextField label="Name" value={name} onChange={setName} autoFocus={!draft.name} />
        <div className="row gap10">
          <DecimalField label="Volume (mL)" value={totalMlInput} onChange={setTotal} className="w1" flagEmpty={false} showError />
          <DecimalField label="mL per Dose" value={drawMlInput} onChange={setDraw} className="w1" flagEmpty={false} showError />
        </div>
        <Select
          label="Schedule"
          value={frequencyLabel}
          options={FREQUENCY_OPTIONS.map((f) => f.label)}
          optionLabel={(l) => l}
          onChange={setFrequencyLabel}
        />
        <p className={forecast ? 'accent strong' : 'muted'}>
          {forecast ? vialDurationSummary(forecast) : 'Enter the volume and mL per dose to see how long it lasts.'}
        </p>
        <div className="row gap10">
          <DateField label="Mixed or Opened" value={mixedAt} onChange={setMixedAt} className="w1" />
          <DecimalField label="Discard after (days, optional)" value={discardInput} onChange={setDiscardInput} className="w1" flagEmpty={false} showError />
        </div>
        <button type="submit" className="btn filled full" disabled={!canAdd}>
          Add Vial
        </button>
      </form>
    </Sheet>
  )
}

function VialCard({
  vial,
  color,
  forecast,
  onDraw,
  onRemove,
}: {
  vial: VialRecord
  color: string
  forecast: VialForecast | null
  onDraw: (ml: number) => void
  onRemove: () => void
}) {
  const [drawInput, setDrawInput] = useState('')
  const past = isPastDiscard(vial, Date.now())
  const ml = positiveOrNull(drawInput)
  return (
    <section className={`card vial-card ${forecast?.isLow || past ? 'low' : ''}`}>
      <div className="row gap14">
        <VialGraphic fraction={vial.totalMl > 0 ? vial.remainingMl / vial.totalMl : 0} color={color} />
        <div className="grow stack gap4">
          <h2 className="card-title">{vial.name}</h2>
          <p className="vial-amount">
            <b>
              <AnimatedNumber value={vial.remainingMl} digits={2} />
            </b>{' '}
            of {fixed(vial.totalMl, 2)} mL left
          </p>
          {forecast && (
            <>
              <p className="muted small">{vialDurationSummary(forecast)}</p>
              {forecast.isLow && <WarningText>Running low</WarningText>}
              {forecast.discardComesFirst && <WarningText>You'll reach the discard date before it runs out.</WarningText>}
            </>
          )}
          <p className="muted tiny">Mixed or opened {formatDate(vial.mixedAtMillis)}</p>
          {vial.discardAtMillis != null &&
            (past ? (
              <WarningText>Past discard date ({formatDate(vial.discardAtMillis)})</WarningText>
            ) : (
              <p className="muted tiny">Discard on {formatDate(vial.discardAtMillis)}</p>
            ))}
        </div>
      </div>
      <form
        className="row center gap10"
        onSubmit={(e) => {
          e.preventDefault()
          if (ml === null) return
          onDraw(ml)
          setDrawInput('')
        }}
      >
        <DecimalField label="Draw (mL)" value={drawInput} onChange={setDrawInput} className="grow" flagEmpty={false} />
        <button type="submit" className="btn filled" disabled={ml === null}>
          Record
        </button>
        <IconButton icon="delete" label={`Remove ${vial.name}`} onClick={onRemove} />
      </form>
    </section>
  )
}
