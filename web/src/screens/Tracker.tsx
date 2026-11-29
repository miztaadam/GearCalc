import { useMemo, useRef, useState, type CSSProperties } from 'react'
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
} from '../ui'
import { formatDate, formatTime, useMessages, useNow } from '../uiHelpers'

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
const fullDateFormat = new Intl.DateTimeFormat(undefined, { weekday: 'long', month: 'long', day: 'numeric', year: 'numeric' })

const weekdayShort = (weekday: number) => weekdayFormat.format(new Date(2026, 0, 4 + weekday))

const orderedWeekdays = Array.from({ length: 7 }, (_, i) => (FIRST_DAY_OF_WEEK + i) % 7)

export const AddButton = ({ label, onClick }: { label: string; onClick: () => void }) => (
  <button type="button" className="fab" onClick={onClick}>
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
  const [editingReminder, setEditingReminder] = useState<ReminderRecord | null>(null)
  const [sectionDir, setSectionDir] = useState(0)

  const handleSectionChange = (next: LogSection) => {
    if (next === section) return
    const order = SECTIONS.map((s) => s.value)
    setSectionDir(Math.sign(order.indexOf(next) - order.indexOf(section)))
    onSectionChange(next)
  }

  return (
    <div
      className={`screen ${section === 'CALENDAR' ? 'calendar-screen' : ''} ${sectionDir > 0 ? 'slide-right' : sectionDir < 0 ? 'slide-left' : ''}`}
    >
      <Segmented label="Log section" idPrefix="log" options={SECTIONS} value={section} onChange={handleSectionChange} />
      {section !== 'HISTORY' && (
        <button type="button" className="btn outlined full" onClick={() => setCycleOpen(true)}>
          <Icon name="add" size={18} /> Start Cycle from Preset
        </button>
      )}
      {vm.unreadable > 0 && <WarningText>{vm.unreadable} saved record(s) couldn't be read and were skipped.</WarningText>}

      <div role="tabpanel" id={`log-panel-${section}`} aria-labelledby={`log-tab-${section}`}>
        {section === 'HISTORY' && <HistoryList vm={vm} onLogDose={() => vm.startDraft()} />}
        {section === 'CALENDAR' && <DoseCalendar vm={vm} />}
        {section === 'REMINDERS' && (
          <ReminderList
            vm={vm}
            onAddReminder={() => setReminderOpen(true)}
            onStartCycle={() => setCycleOpen(true)}
            onEditReminder={(r) => setEditingReminder(r)}
          />
        )}
      </div>

      {section === 'REMINDERS' ? (
        <AddButton label="Add Reminder" onClick={() => setReminderOpen(true)} />
      ) : (
        <AddButton label="Log Dose" onClick={() => vm.startDraft()} />
      )}

      {vm.draft && <LogEntrySheet vm={vm} />}
      {cycleOpen && <CycleSheet vm={vm} onClose={() => setCycleOpen(false)} />}
      {(reminderOpen || editingReminder) && (
        <ReminderSheet
          vm={vm}
          editing={editingReminder ?? undefined}
          onClose={() => {
            setReminderOpen(false)
            setEditingReminder(null)
          }}
        />
      )}
    </div>
  )
}

function SiteRotationStrip({ entries, now }: { entries: Tracker['entries']; now: number }) {
  const suggested = suggestNextSite(INJECTION_SITES, entries.map((e) => e.site))
  const today = startOfDay(now)
  const lastUsedBySite = new Map<string, number>()
  for (const e of entries) {
    if (e.site && !lastUsedBySite.has(e.site)) lastUsedBySite.set(e.site, e.takenAtMillis)
  }

  return (
    <section className="card compact rotation-card" aria-label="Site rotation">
      <div className="row center between gap8">
        <span className="label-text">Site rotation</span>
        {suggested && <span className="tiny accent strong">Next: {suggested}</span>}
      </div>
      <div className="site-strip">
        {INJECTION_SITES.map((s) => {
          const last = lastUsedBySite.get(s)
          const daysAgo = last != null ? Math.max(0, Math.round((today - startOfDay(last)) / 86_400_000)) : null
          const isNext = s === suggested
          const freshness = daysAgo === null ? 'Fresh' : daysAgo === 0 ? 'Today' : `${daysAgo}d ago`
          return (
            <div key={s} className={`site-pill ${isNext ? 'is-next' : ''} ${daysAgo === 0 ? 'is-recent' : ''}`}>
              <span className="site-name">{s.replace('Left ', 'L ').replace('Right ', 'R ')}</span>
              <span className="site-age">{freshness}</span>
            </div>
          )
        })}
      </div>
    </section>
  )
}

function HistoryList({ vm, onLogDose }: { vm: Tracker; onLogDose: () => void }) {
  const messages = useMessages()
  const now = useNow()
  const [filter, setFilter] = useState<string>('ALL')

  const compounds = useMemo(() => [...new Set(vm.entries.map((e) => e.compound))], [vm.entries])
  const activeFilter = filter !== 'ALL' && compounds.includes(filter) ? filter : 'ALL'
  const visibleEntries = activeFilter === 'ALL' ? vm.entries : vm.entries.filter((e) => e.compound === activeFilter)

  if (vm.entries.length === 0)
    return (
      <EmptyState art={<SyringeGraphic syringe={DEFAULT_SYRINGE} segments={[]} />} title="No injections logged yet">
        <p className="muted">Log one here, or tap Log Dose on a calculator result and the details come prefilled.</p>
        <button type="button" className="btn filled empty-cta" onClick={onLogDose}>
          <Icon name="add" size={18} /> Log First Dose
        </button>
      </EmptyState>
    )

  const byDay = new Map<number, typeof vm.entries>()
  for (const e of visibleEntries) {
    const day = startOfDay(e.takenAtMillis)
    byDay.set(day, [...(byDay.get(day) ?? []), e])
  }
  const today = startOfDay(now)
  const dayLabel = (day: number) => (day === today ? 'Today' : day === addDays(today, -1) ? 'Yesterday' : formatDate(day))

  return (
    <div className="history section-in">
      <SiteRotationStrip entries={vm.entries} now={now} />

      {compounds.length > 1 && (
        <div className="chips history-filter" role="group" aria-label="Filter by compound">
          <button
            type="button"
            className={`chip ${activeFilter === 'ALL' ? 'selected' : ''}`}
            aria-pressed={activeFilter === 'ALL'}
            onClick={() => setFilter('ALL')}
          >
            All ({vm.entries.length})
          </button>
          {compounds.map((c) => (
            <button
              key={c}
              type="button"
              className={`chip ${activeFilter === c ? 'selected' : ''}`}
              aria-pressed={activeFilter === c}
              onClick={() => setFilter(c)}
            >
              {c}
            </button>
          ))}
        </div>
      )}

      {[...byDay.entries()].map(([day, entries]) => (
        <section key={day} className="day-group">
          <h2 className="day-head">{dayLabel(day)}</h2>
          <ul className="list timeline">
            {entries.map((entry) => (
              <li key={entry.id} className="list-item timeline-item">
                <span className="timeline-time">{formatTime(entry.takenAtMillis)}</span>
                <button type="button" className="list-main" onClick={() => vm.startEditing(entry)}>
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
  const now = useNow()
  const draft = vm.draft!
  const set = (change: Partial<typeof draft>) => vm.setDraft({ ...draft, ...change })

  const hasStackDraws = draft.stackDraws.length > 0
  const stackTotalMl = hasStackDraws ? draft.stackDraws.reduce((s, d) => s + d.volumeMl, 0) : null
  const selectedVial = vm.vials.find((v) => v.id === draft.vialId) ?? null
  const selectedReminder = vm.reminders.find((r) => r.id === draft.reminderId) ?? null
  const suggestedSite = suggestNextSite(INJECTION_SITES, vm.entries.map((e) => e.site))
  const site = draft.site ?? suggestedSite ?? INJECTION_SITES[0]
  const volumeMl = hasStackDraws ? stackTotalMl : positiveOrNull(draft.volumeInput)
  const isFuture = draft.takenAtMillis > now
  const compoundErr = draft.compound.trim() === '' ? 'Required' : null
  const hasValidVolume = hasStackDraws || (draft.volumeInput.trim() === '' && selectedVial === null) || volumeMl !== null
  const canSave = compoundErr === null && fieldError(draft.doseAmount) === null && hasValidVolume && !isFuture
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
        {hasStackDraws ? (
          <div className="stack gap4">
            <span className="label-text">Draws from</span>
            {draft.stackDraws.map((d) => {
              const vial = vm.vials.find((v) => v.id === d.vialId)
              if (!vial) return null
              const already = (editing ? draws(editing) : [])
                .filter((x) => x.vialId === vial.id)
                .reduce((s, x) => s + x.volumeMl, 0)
              return (
                <div key={d.vialId} className="stack gap4">
                  <p>
                    {vial.name}: {trimNumber(d.volumeMl)} mL
                  </p>
                  {d.volumeMl > vial.remainingMl + already + EPSILON && (
                    <WarningText>This is more than {vial.name} has left on record.</WarningText>
                  )}
                  {isPastDiscard(vial, draft.takenAtMillis) && (
                    <WarningText>{vial.name} is past the discard date you set.</WarningText>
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
        <TextField
          label="Compound"
          value={draft.compound}
          onChange={(compound) => set({ compound })}
          error={compoundErr}
          showError
        />
        <div className="row gap10">
          <DecimalField
            label="Dose"
            value={draft.doseAmount}
            onChange={(doseAmount) => set({ doseAmount })}
            className="w1"
            flagEmpty
            showError
          />
          <Select label="Unit" value={draft.doseUnit} options={DOSE_UNITS} optionLabel={(u) => u} onChange={(doseUnit) => set({ doseUnit })} className="w1" />
        </div>
        {hasStackDraws ? (
          <TextField
            label="Total Volume (mL, from stack draws)"
            value={stackTotalMl != null ? trimNumber(stackTotalMl) : ''}
            onChange={() => {}}
            readOnly
          />
        ) : (
          <DecimalField
            label={selectedVial ? 'Volume Drawn (mL)' : 'Volume (mL, optional)'}
            value={draft.volumeInput}
            onChange={(volumeInput) => set({ volumeInput })}
            flagEmpty={selectedVial !== null}
            showError
          />
        )}
        {!hasStackDraws && selectedVial && (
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

function WebReminderBanner() {
  const messages = useMessages()
  const supported = typeof window !== 'undefined' && 'Notification' in window
  const [permission, setPermission] = useState<NotificationPermission | 'unsupported'>(() =>
    supported ? Notification.permission : 'unsupported',
  )

  return (
    <div className="info-banner" role="note">
      <Icon name="info" size={16} />
      <div className="grow stack gap4">
        <p className="small">
          <strong>Web reminders only fire while this tab is open.</strong>{' '}
          {permission === 'granted' && 'Browser notifications are enabled.'}
          {permission === 'denied' && 'Browser notifications are blocked in site settings.'}
          {permission === 'default' && 'Enable notifications to get desktop/browser alerts while open.'}
          {permission === 'unsupported' && 'In-app toast alerts will appear while this tab is open.'}
        </p>
      </div>
      {permission === 'default' && (
        <button
          type="button"
          className="btn outlined banner-btn"
          onClick={() => {
            Notification.requestPermission().then((p) => {
              setPermission(p)
              messages.show(p === 'granted' ? 'Notifications enabled' : 'Notifications remain off')
            })
          }}
        >
          Enable
        </button>
      )}
    </div>
  )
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
  const now = useNow()
  const [presetName, setPresetName] = useState<string | null>(vm.presetsForCycles[0]?.cycleName ?? null)
  const [startDay, setStartDay] = useState(() => Date.now())
  const [firstWeekday, setFirstWeekday] = useState(() => new Date().getDay())
  const [secondWeekday, setSecondWeekday] = useState(() => pairedWeekday(new Date().getDay()))
  const [hour, setHour] = useState(9)
  const [minute, setMinute] = useState(0)

  const preset = vm.presetsForCycles.find((p) => p.cycleName === presetName) ?? null
  const frequency = frequencyFor(preset?.frequencyLabel)
  const weekdayCount = frequency ? fixedWeekdayCount(frequency) : 0
  const start = cycleStart(startDay, hour, minute, [firstWeekday, secondWeekday].slice(0, weekdayCount), now)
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
          <WebReminderBanner />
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
          {alreadyRunning && <WarningText severity="advisory">This preset already has a cycle running.</WarningText>}
          <button
            type="button"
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

function ReminderList({
  vm,
  onAddReminder,
  onStartCycle,
  onEditReminder,
}: {
  vm: Tracker
  onAddReminder: () => void
  onStartCycle: () => void
  onEditReminder: (r: ReminderRecord) => void
}) {
  const messages = useMessages()
  if (vm.reminders.length === 0)
    return (
      <div className="stack gap12 section-in">
        <WebReminderBanner />
        <EmptyState art={<Icon name="bell" size={44} />} title="No reminders yet">
          <p className="muted">Add one, or start a cycle from a saved Oil Stack preset, and the calendar fills in.</p>
          <div className="row center gap8 empty-cta">
            <button type="button" className="btn filled" onClick={onAddReminder}>
              <Icon name="add" size={18} /> Add Reminder
            </button>
            {vm.presetsForCycles.length > 0 && (
              <button type="button" className="btn outlined" onClick={onStartCycle}>
                Start Cycle
              </button>
            )}
          </div>
        </EmptyState>
      </div>
    )
  return (
    <div className="stack gap12 pad-bottom section-in">
      <WebReminderBanner />
      <ul className="list card list-card">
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
            <IconButton icon="edit" label={`Edit ${r.label} reminder`} onClick={() => onEditReminder(r)} />
            <Switch checked={r.enabled} label={`${r.label} reminder on`} onChange={(on) => vm.setReminderEnabled(r, on)} />
            <IconButton
              icon="delete"
              label={`Delete ${r.label} reminder`}
              onClick={() => messages.offerUndo('Reminder deleted', vm.deleteReminder(r))}
            />
          </li>
        ))}
      </ul>
    </div>
  )
}

function ReminderSheet({ vm, editing, onClose }: { vm: Tracker; editing?: ReminderRecord; onClose: () => void }) {
  const messages = useMessages()
  const now = useNow()
  const initialDate = editing ? new Date(editing.startMillis) : null
  const initialFirstDay = initialDate ? initialDate.getDay() : new Date(now).getDay()
  const initialSecondDay =
    editing && editing.weekOffsets.length > 1
      ? new Date(addDays(editing.startMillis, editing.weekOffsets[1])).getDay()
      : pairedWeekday(initialFirstDay)

  const [label, setLabel] = useState(editing?.label ?? '')
  const [frequency, setFrequency] = useState(() => frequencyFor(editing?.frequencyLabel) ?? DEFAULT_FREQUENCY)
  const [startDay, setStartDay] = useState(() => editing?.startMillis ?? Date.now())
  const [firstWeekday, setFirstWeekday] = useState(initialFirstDay)
  const [secondWeekday, setSecondWeekday] = useState(initialSecondDay)
  const [useFixedDays, setUseFixedDays] = useState(() => (editing ? editing.weekOffsets.length > 0 : false))
  const [hour, setHour] = useState(initialDate ? initialDate.getHours() : 9)
  const [minute, setMinute] = useState(initialDate ? initialDate.getMinutes() : 0)
  const [doseAmount, setDoseAmount] = useState(editing?.doseAmount ?? '')
  const [doseUnit, setDoseUnit] = useState(editing?.doseUnit ?? DOSE_UNITS[0])
  const [weeks, setWeeks] = useState(editing?.cycleWeeks != null ? trimNumber(editing.cycleWeeks) : '')

  const weekdayCount = fixedWeekdayCount(frequency)
  const canAdd =
    label.trim() !== '' &&
    (doseAmount.trim() === '' || fieldError(doseAmount) === null) &&
    (weeks.trim() === '' || fieldError(weeks) === null)

  return (
    <Sheet title={editing ? 'Edit Reminder' : 'Add Reminder'} onClose={onClose}>
      <form
        className="stack"
        onSubmit={(e) => {
          e.preventDefault()
          if (!canAdd) return
          const w = parsePositive(weeks)
          const chosenWeekdays = useFixedDays && weekdayCount > 0 ? [firstWeekday, secondWeekday].slice(0, weekdayCount) : []
          const initialWeekdayCount = editing ? fixedWeekdayCount(frequencyFor(editing.frequencyLabel) ?? DEFAULT_FREQUENCY) : 0
          const initialWeekdays =
            editing && editing.weekOffsets.length > 0 && initialWeekdayCount > 0
              ? [initialFirstDay, initialSecondDay].slice(0, initialWeekdayCount)
              : []
          const scheduleUnchanged =
            editing != null &&
            initialDate != null &&
            frequency.label === editing.frequencyLabel &&
            startOfDay(startDay) === startOfDay(editing.startMillis) &&
            hour === initialDate.getHours() &&
            minute === initialDate.getMinutes() &&
            chosenWeekdays.length === initialWeekdays.length &&
            chosenWeekdays.every((d, i) => d === initialWeekdays[i])
          const start = scheduleUnchanged
            ? { startMillis: editing.startMillis, weekOffsets: editing.weekOffsets }
            : cycleStart(startDay, hour, minute, chosenWeekdays, now)
          if (editing) {
            vm.updateReminder({
              ...editing,
              label: label.trim(),
              frequencyLabel: frequency.label,
              startMillis: start.startMillis,
              weekOffsets: start.weekOffsets,
              doseAmount,
              doseUnit,
              cycleWeeks: w.ok ? w.value : null,
            })
            messages.show('Reminder updated')
          } else {
            vm.addReminder(label, frequency, startDay, hour, minute, doseAmount, doseUnit, w.ok ? w.value : null, start)
            askForNotifications(messages.show)
          }
          onClose()
        }}
      >
        <TextField label="Compound" value={label} onChange={setLabel} autoFocus={!editing} error={label.trim() === '' ? 'Required' : null} showError />
        <Select label="Schedule" value={frequency} options={FREQUENCY_OPTIONS} optionLabel={(f) => f.label} onChange={setFrequency} />
        {weekdayCount > 0 && (
          <div className="row center between">
            <span className="label-text">Pin on specific weekdays</span>
            <Switch checked={useFixedDays} onChange={setUseFixedDays} label="Pin on specific weekdays" />
          </div>
        )}
        {useFixedDays && weekdayCount > 0 && (
          <WeekdayPicker
            label={weekdayCount > 1 ? 'First Injection Day' : 'Injection Day'}
            selected={firstWeekday}
            onSelect={(w) => {
              setFirstWeekday(w)
              setSecondWeekday(pairedWeekday(w))
            }}
          />
        )}
        {useFixedDays && weekdayCount > 1 && (
          <WeekdayPicker label="Second Injection Day" selected={secondWeekday} onSelect={setSecondWeekday} unavailable={firstWeekday} />
        )}
        <div className="row gap10">
          <DateField label={useFixedDays && weekdayCount > 0 ? 'From' : 'Starts'} value={startDay} onChange={setStartDay} className="w1" />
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
          {editing ? 'Save Reminder' : 'Add Reminder'}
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
        <button type="button" className="btn text" onClick={onLog}>
          Log
        </button>
      )}
    </div>
  )
}

function DoseCalendar({ vm }: { vm: Tracker }) {
  const now = useNow()
  const today = startOfDay(now)
  const [monthOffset, setMonthOffsetState] = useState(0)
  const [monthDirection, setMonthDirection] = useState(0)
  const [selectedDay, setSelectedDay] = useState(today)
  const dayRefs = useRef(new Map<number, HTMLButtonElement | null>())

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

  // Ensure one day in the visible month is always tabbable (roving tabIndex).
  const activeDayInMonth =
    selectedDay >= monthStart && selectedDay < monthEnd
      ? selectedDay
      : today >= monthStart && today < monthEnd
        ? today
        : monthStart

  const moveFocusToDay = (targetDay: number) => {
    const targetDate = new Date(targetDay)
    const targetMonthOffset =
      (targetDate.getFullYear() - base.getFullYear()) * 12 + (targetDate.getMonth() - base.getMonth())
    setSelectedDay(targetDay)
    if (targetMonthOffset !== monthOffset) {
      setMonthOffset(targetMonthOffset)
    }
    requestAnimationFrame(() => {
      dayRefs.current.get(targetDay)?.focus()
    })
  }

  return (
    <div className="calendar-layout pad-bottom section-in">
      <div className="calendar-main stack gap14">
        {reminders.length === 0 && <p className="muted">Add a reminder to see scheduled doses here.</p>}

        <SectionCard title="Calendar">
          <div className="row center between gap8">
            <IconButton icon="left" label="Previous month" onClick={() => setMonthOffset(monthOffset - 1)} />
            <div className="row center gap8">
              <h3 className="month-title">{monthTitleFormat.format(month)}</h3>
              {monthOffset !== 0 && (
                <button
                  type="button"
                  className="chip"
                  onClick={() => {
                    setMonthOffset(0)
                    setSelectedDay(today)
                  }}
                >
                  Today
                </button>
              )}
            </div>
            <IconButton icon="right" label="Next month" onClick={() => setMonthOffset(monthOffset + 1)} />
          </div>
          <div
            className={`month-grid ${monthDirection > 0 ? 'from-right' : monthDirection < 0 ? 'from-left' : ''}`}
            role="grid"
            aria-label={monthTitleFormat.format(month)}
            key={monthOffset}
          >
            <div role="row" className="month-row">
              {orderedWeekdays.map((w) => (
                <div key={w} className="weekday-head" role="columnheader">
                  {weekdayShort(w)}
                </div>
              ))}
            </div>
            {weeks.map((week, wi) => (
              <div key={wi} role="row" className="month-row">
                {week.map((dayOfMonth, di) => {
                  if (dayOfMonth === null) return <div key={`b-${wi}-${di}`} role="gridcell" aria-disabled="true" />
                  const day = new Date(month.getFullYear(), month.getMonth(), dayOfMonth).getTime()
                  const statuses = [...new Set((dosesByDay.get(day) ?? []).map((d) => d.status))]
                  const hasEntry = entriesByDay.has(day)
                  const showLogged = hasEntry && !statuses.includes('TAKEN')
                  const summary = [
                    fullDateFormat.format(day),
                    ...statuses.map((s) => STATUS_LABEL[s]),
                    ...(showLogged ? ['Logged'] : []),
                  ].join(', ')
                  return (
                    <button
                      key={day}
                      ref={(el) => {
                        if (el) dayRefs.current.set(day, el)
                        else dayRefs.current.delete(day)
                      }}
                      type="button"
                      role="gridcell"
                      tabIndex={day === activeDayInMonth ? 0 : -1}
                      aria-label={summary}
                      aria-selected={day === selectedDay}
                      className={`day ${day === today ? 'today' : ''} ${day === selectedDay ? 'selected' : ''}`}
                      onClick={() => setSelectedDay(day)}
                      onKeyDown={(e) => {
                        if (e.key === 'ArrowRight') {
                          e.preventDefault()
                          moveFocusToDay(addDays(day, 1))
                        } else if (e.key === 'ArrowLeft') {
                          e.preventDefault()
                          moveFocusToDay(addDays(day, -1))
                        } else if (e.key === 'ArrowDown') {
                          e.preventDefault()
                          moveFocusToDay(addDays(day, 7))
                        } else if (e.key === 'ArrowUp') {
                          e.preventDefault()
                          moveFocusToDay(addDays(day, -7))
                        } else if (e.key === 'Home') {
                          e.preventDefault()
                          moveFocusToDay(addDays(day, -di))
                        } else if (e.key === 'End') {
                          e.preventDefault()
                          moveFocusToDay(addDays(day, 6 - di))
                        }
                      }}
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
            ))}
          </div>
          <div className="legend">
            {DOSE_STATUSES.map((s) => (
              <span key={s} className="row center gap4">
                <StatusDot status={s} size={8} />
                <span className="muted tiny">{STATUS_LABEL[s]}</span>
              </span>
            ))}
            <span className="row center gap4">
              <StatusDot size={8} color="var(--primary)" />
              <span className="muted tiny">Logged</span>
            </span>
          </div>
        </SectionCard>
      </div>

      <div className="calendar-side stack gap14">
        {dueNow.length > 0 && (
          <SectionCard title="Due now" className="due-card">
            {dueNow.map((d) => (
              <DoseRow
                key={`${d.reminderId}-${d.atMillis}`}
                dose={d}
                onLog={() => vm.startDraftForReminder(d.reminderId, d.atMillis)}
              />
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
            <button key={e.id} type="button" className="day-entry" onClick={() => vm.startEditing(e)}>
              <span className="timeline-time">{formatTime(e.takenAtMillis)}</span>
              <span className="grow">{e.compound}</span>
              <span className="dose-tag">
                {e.doseAmount} {e.doseUnit}
              </span>
            </button>
          ))}
        </SectionCard>
      </div>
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
  const now = useNow()
  const [editingVial, setEditingVial] = useState<VialRecord | null>(null)
  const openNewVial = () =>
    vm.setVialDraft({ name: '', totalMlInput: '', drawMlInput: '', frequencyLabel: DEFAULT_FREQUENCY.label })

  return (
    <div className="screen">
      {vm.unreadable > 0 && <WarningText>{vm.unreadable} saved record(s) couldn't be read and were skipped.</WarningText>}
      {vm.vials.length === 0 ? (
        <EmptyState art={<VialGraphic fraction={0} color="" empty />} title="No vials tracked yet">
          <p className="muted">Add one here, or tap Add to Vials on a calculator result and the volume comes prefilled.</p>
          <button type="button" className="btn filled empty-cta" onClick={openNewVial}>
            <Icon name="add" size={18} /> Add First Vial
          </button>
        </EmptyState>
      ) : (
        <div className="vials-grid pad-bottom">
          {vm.vials.map((v, i) => (
            <VialCard
              key={v.id}
              color={colorAt(i)}
              vial={v}
              now={now}
              forecast={vm.forecast(v, now)}
              onDraw={(ml) => {
                const undo = vm.recordDraw(v, ml)
                messages.offerUndo(`Drew ${trimNumber(ml)} mL from ${v.name}`, undo)
              }}
              onEdit={() => setEditingVial(v)}
              onRemove={() => messages.offerUndo(`${v.name} removed`, vm.deleteVial(v))}
            />
          ))}
        </div>
      )}
      <AddButton label="Add Vial" onClick={openNewVial} />
      {vm.vialDraft && <VialSheet vm={vm} draft={vm.vialDraft} onClose={() => vm.setVialDraft(null)} />}
      {editingVial && (
        <VialSheet
          vm={vm}
          editing={editingVial}
          draft={{
            name: editingVial.name,
            totalMlInput: trimNumber(editingVial.totalMl),
            drawMlInput: editingVial.plannedDrawMl != null ? trimNumber(editingVial.plannedDrawMl) : '',
            frequencyLabel: editingVial.plannedFrequencyLabel ?? DEFAULT_FREQUENCY.label,
          }}
          onClose={() => setEditingVial(null)}
        />
      )}
    </div>
  )
}

function VialSheet({
  vm,
  draft,
  editing,
  onClose,
}: {
  vm: Tracker
  draft: VialDraft
  editing?: VialRecord
  onClose: () => void
}) {
  const messages = useMessages()
  const now = useNow()
  const [name, setName] = useState(draft.name)
  const [totalMlInput, setTotal] = useState(draft.totalMlInput)
  const [remainingMlInput, setRemaining] = useState(editing ? trimNumber(editing.remainingMl) : '')
  const [drawMlInput, setDraw] = useState(draft.drawMlInput)
  const [frequencyLabel, setFrequencyLabel] = useState(draft.frequencyLabel)
  const [mixedAt, setMixedAt] = useState(() => editing?.mixedAtMillis ?? Date.now())
  const [discardInput, setDiscardInput] = useState(() => {
    if (editing?.discardAtMillis != null) {
      const days = Math.max(1, Math.round((startOfDay(editing.discardAtMillis) - startOfDay(editing.mixedAtMillis)) / 86_400_000))
      return String(days)
    }
    return ''
  })

  const totalMl = positiveOrNull(totalMlInput)
  const remainingCheck = parsePositive(remainingMlInput)
  const remainingParsed = remainingCheck.ok ? remainingCheck.value : remainingCheck.message === 'Must be above 0' ? 0 : null
  const remainingValid = !editing || (remainingParsed !== null && (totalMl === null || remainingParsed <= totalMl + EPSILON))
  const drawMl = positiveOrNull(drawMlInput)
  const discardDays = positiveOrNull(discardInput)
  const discardValid = discardInput.trim() === '' || (discardDays !== null && discardDays >= 1)
  const clampedDiscardDays = discardDays !== null && discardDays >= 1 ? Math.max(1, Math.round(discardDays)) : null

  const vial: VialRecord | null =
    totalMl !== null
      ? {
          ...(editing ?? vm.newVial(name, totalMl, mixedAt, drawMl, frequencyLabel)),
          name: name.trim(),
          totalMl,
          remainingMl: editing ? Math.min(totalMl, remainingParsed ?? editing.remainingMl) : totalMl,
          mixedAtMillis: mixedAt,
          plannedDrawMl: drawMl,
          plannedFrequencyLabel: frequencyLabel,
          discardAtMillis: clampedDiscardDays !== null ? addDays(startOfDay(mixedAt), clampedDiscardDays) : null,
        }
      : null
  const forecast = vial ? vm.forecast(vial, now) : null
  const canSave =
    name.trim() !== '' &&
    vial !== null &&
    remainingValid &&
    (drawMlInput.trim() === '' || drawMl !== null) &&
    discardValid

  return (
    <Sheet title={editing ? 'Edit Vial' : 'Add Vial'} onClose={onClose}>
      <form
        className="stack"
        onSubmit={(e) => {
          e.preventDefault()
          if (!canSave || !vial) return
          if (editing) {
            vm.updateVialRecord(vial)
            messages.show('Vial updated')
          } else {
            vm.addVial(vial)
          }
          onClose()
        }}
      >
        <TextField label="Name" value={name} onChange={setName} autoFocus={!draft.name} error={name.trim() === '' ? 'Required' : null} showError />
        <div className="row gap10">
          <DecimalField label="Volume (mL)" value={totalMlInput} onChange={setTotal} className="w1" flagEmpty={false} showError />
          {editing ? (
            <TextField
              label="Remaining (mL)"
              value={remainingMlInput}
              onChange={setRemaining}
              inputMode="decimal"
              className="w1"
              error={!remainingValid ? (remainingParsed !== null && totalMl !== null && remainingParsed > totalMl ? 'Exceeds total volume' : 'Must be 0 or above') : null}
              showError
            />
          ) : (
            <DecimalField label="mL per Dose" value={drawMlInput} onChange={setDraw} className="w1" flagEmpty={false} showError />
          )}
        </div>
        {editing && (
          <DecimalField label="mL per Dose" value={drawMlInput} onChange={setDraw} flagEmpty={false} showError />
        )}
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
          <TextField
            label="Discard after (days, optional)"
            value={discardInput}
            onChange={(v) => setDiscardInput(v.replace(/[^0-9.,]/g, ''))}
            inputMode="decimal"
            className="w1"
            error={!discardValid ? 'Must be at least 1 day' : null}
            showError
          />
        </div>
        <button type="submit" className="btn filled full" disabled={!canSave}>
          {editing ? 'Save Vial' : 'Add Vial'}
        </button>
      </form>
    </Sheet>
  )
}

function VialCard({
  vial,
  color,
  now,
  forecast,
  onDraw,
  onEdit,
  onRemove,
}: {
  vial: VialRecord
  color: string
  now: number
  forecast: VialForecast | null
  onDraw: (ml: number) => void
  onEdit: () => void
  onRemove: () => void
}) {
  const [drawInput, setDrawInput] = useState('')
  const past = isPastDiscard(vial, now)
  const ml = positiveOrNull(drawInput)
  const isEmpty = vial.remainingMl <= EPSILON
  const plannedMl = vial.plannedDrawMl != null && vial.plannedDrawMl > 0 ? vial.plannedDrawMl : null
  const customOverRemaining = ml !== null && ml > vial.remainingMl + EPSILON

  return (
    <section className={`card vial-card ${forecast?.isLow || past ? 'low' : ''}`}>
      <div className="row gap14">
        <VialGraphic fraction={vial.totalMl > 0 ? vial.remainingMl / vial.totalMl : 0} color={color} empty={isEmpty} />
        <div className="grow stack gap4">
          <div className="row center between gap8">
            <div className="row center gap6 grow">
              <h2 className="card-title">{vial.name}</h2>
              {past && <span className="status-pill danger">Past discard</span>}
              {!past && forecast?.isLow && <span className="status-pill warn">Low</span>}
            </div>
            <IconButton icon="edit" label={`Edit ${vial.name}`} onClick={onEdit} />
          </div>
          <p className="vial-amount">
            <b>
              <AnimatedNumber value={vial.remainingMl} digits={2} />
            </b>{' '}
            of {fixed(vial.totalMl, 2)} mL left
          </p>
          {forecast && (
            <>
              <p className="muted small">{vialDurationSummary(forecast)}</p>
              {forecast.isLow && <WarningText severity="advisory">Running low</WarningText>}
              {forecast.discardComesFirst && <WarningText severity="advisory">You'll reach the discard date before it runs out.</WarningText>}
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

      {plannedMl !== null && !isEmpty && (
        <div className="stack gap4">
          <button
            type="button"
            className="btn outlined full quick-draw-btn"
            onClick={() => onDraw(plannedMl)}
          >
            <Icon name="science" size={16} />
            Draw {trimNumber(plannedMl)} mL (planned)
          </button>
          {plannedMl > vial.remainingMl + EPSILON && (
            <WarningText severity="advisory">Planned draw exceeds remaining {fixed(vial.remainingMl, 2)} mL (will empty vial).</WarningText>
          )}
        </div>
      )}

      <form
        className="stack gap6"
        onSubmit={(e) => {
          e.preventDefault()
          if (ml === null) return
          onDraw(ml)
          setDrawInput('')
        }}
      >
        <div className="row center gap10">
          <DecimalField label="Draw (mL)" value={drawInput} onChange={setDrawInput} className="grow" flagEmpty={false} showError />
          <button type="submit" className="btn filled" disabled={ml === null}>
            Record
          </button>
          <IconButton icon="delete" label={`Remove ${vial.name}`} onClick={onRemove} />
        </div>
        {customOverRemaining && (
          <WarningText severity="advisory">More than {fixed(vial.remainingMl, 2)} mL left (will clamp to 0.00 mL).</WarningText>
        )}
      </form>
    </section>
  )
}
