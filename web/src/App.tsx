import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import * as store from './logic/storage'
import { addDays, nextOccurrence, trimNumber } from './logic/dose'
import { isPastDiscard, reminderFrequency, scheduledDoses, startOfDay, totalDoses } from './logic/tracking'
import { useBlend, usePeptide, useStack, useTracker } from './state'
import { BlendScreen, PeptideScreen, StackScreen, type AddVialAction, type LogDoseAction } from './screens/Calculators'
import { LogScreen, VialsScreen, type LogSection } from './screens/Tracker'
import { ConfirmDialog, Icon, MessagesProvider, Segmented, Sheet, type IconName } from './ui'
import { formatDate, pad2, useMessages, useNow } from './uiHelpers'
import { transition } from './motion'

type Destination = 'CALCULATE' | 'LOG' | 'VIALS'
type CalculatorMode = 'STACK' | 'PEPTIDE' | 'BLEND'

const OVERDUE_LOOKBACK_DAYS = 8

const DESTINATIONS: { value: Destination; label: string; icon: IconName }[] = [
  { value: 'CALCULATE', label: 'Calculate', icon: 'calculate' },
  { value: 'LOG', label: 'Log', icon: 'calendar' },
  { value: 'VIALS', label: 'Vials', icon: 'science' },
]

const MODES: { value: CalculatorMode; label: string }[] = [
  { value: 'STACK', label: 'Oil Stack' },
  { value: 'PEPTIDE', label: 'Peptide' },
  { value: 'BLEND', label: 'Blend' },
]

const readPref = <T extends string>(key: string, allowed: readonly T[], fallback: T): T => {
  try {
    const v = sessionStorage.getItem(key) as T | null
    return v && allowed.includes(v) ? v : fallback
  } catch {
    return fallback
  }
}
const writePref = (key: string, v: string) => {
  try {
    sessionStorage.setItem(key, v)
  } catch {
    /* ignore */
  }
}

const backupFilename = (ms: number) => {
  const d = new Date(ms)
  return `gearcalc-backup-${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}.json`
}

/** AppsbyAdam tag mark (same geometry as public/favicon.svg), coloured from the brand tokens. */
const Logo = () => (
  <svg className="logo" viewBox="0 0 32 32" fill="none" aria-hidden="true">
    <polygon points="2,2 23,2 30,9 30,30 2,30" fill="var(--aba-tile)" stroke="var(--aba-steel)" strokeWidth="1.6" />
    <path d="M8 8.5L13.8 13L8 17.5" stroke="var(--aba-chalk)" strokeWidth="2.6" strokeLinecap="square" />
    <rect x="15.2" y="15.4" width="5.8" height="2.2" fill="var(--aba-steel)" />
    <rect x="6" y="23.2" width="20" height="2" fill="var(--aba-chalk)" />
    <rect x="8.2" y="20.4" width="2.4" height="7.6" fill="var(--aba-chalk)" />
    <rect x="21.4" y="20.4" width="2.4" height="7.6" fill="var(--aba-chalk)" />
  </svg>
)

interface PendingRestore {
  values: Record<string, string>
  summary: store.BackupSummary
}

export default function App({ dark, onThemeToggle }: { dark: boolean; onThemeToggle: (x: number, y: number) => void }) {
  const messages = useMessages()
  const now = useNow()
  const onStorageError = useCallback(() => {
    messages.show("Couldn't save changes to browser storage.")
  }, [messages])

  const stack = useStack(onStorageError)
  const peptide = usePeptide(onStorageError)
  const blend = useBlend(onStorageError)
  const tracker = useTracker(stack.presets, onStorageError)

  const [destination, setDestinationState] = useState<Destination>(() =>
    readPref('gc-dest', ['CALCULATE', 'LOG', 'VIALS'], 'CALCULATE'),
  )
  const [mode, setModeState] = useState<CalculatorMode>(() => readPref('gc-mode', ['STACK', 'PEPTIDE', 'BLEND'], 'STACK'))
  const [modeDir, setModeDir] = useState(0)
  const [logSection, setLogSection] = useState<LogSection>('HISTORY')
  const [menuOpen, setMenuOpen] = useState(false)
  const [pasteOpen, setPasteOpen] = useState(false)
  const [pasteText, setPasteText] = useState('')
  const [pendingRestore, setPendingRestore] = useState<PendingRestore | null>(null)
  const fileInput = useRef<HTMLInputElement>(null)
  const menuRef = useRef<HTMLDivElement>(null)
  const menuBtnRef = useRef<HTMLButtonElement>(null)

  const setDestination = (d: Destination) => {
    if (d === destination) return
    const order = DESTINATIONS.map((x) => x.value)
    // Screens slide the way the nav reads: later tabs come in from the right.
    transition('nav', () => setDestinationState(d), { '--vt-dir': order.indexOf(d) > order.indexOf(destination) ? '1' : '-1' })
    writePref('gc-dest', d)
  }
  const setMode = (m: CalculatorMode) => {
    if (m === mode) return
    const order = MODES.map((x) => x.value)
    setModeDir(Math.sign(order.indexOf(m) - order.indexOf(mode)))
    setModeState(m)
    writePref('gc-mode', m)
  }

  // Nav status badges: due doses (Log) and low/expired vials (Vials).
  const dueCount = useMemo(() => {
    const today = startOfDay(now)
    return tracker.reminders
      .filter((r) => r.enabled)
      .flatMap((r) => scheduledDoses(r, tracker.entries, addDays(today, -OVERDUE_LOOKBACK_DAYS), addDays(today, 1), now))
      .filter((d) => d.status === 'DUE').length
  }, [tracker.reminders, tracker.entries, now])

  const vialAlertCount = useMemo(
    () => tracker.vials.filter((v) => isPastDiscard(v, now) || tracker.forecast(v, now)?.isLow).length,
    [tracker, now],
  )

  const badgeFor = (d: Destination): number => (d === 'LOG' ? dueCount : d === 'VIALS' ? vialAlertCount : 0)

  // Keep linked reminders in step with their presets.
  const { syncPresets } = tracker
  useEffect(() => {
    syncPresets(stack.presets)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [stack.presets])

  // Reminders only fire while this page is open: a browser tab can't wake itself up like an Android alarm.
  const remindersRef = useRef(tracker.reminders)
  const entriesRef = useRef(tracker.entries)
  useEffect(() => {
    remindersRef.current = tracker.reminders
    entriesRef.current = tracker.entries
  }, [tracker.reminders, tracker.entries])

  useEffect(() => {
    let lastCheck = Date.now()
    const id = window.setInterval(() => {
      const checkNow = Date.now()
      const fired: string[] = []
      for (const r of remindersRef.current) {
        const f = reminderFrequency(r)
        if (!r.enabled || !f) continue
        const due = nextOccurrence(r.startMillis, f.pinsPerWeek, lastCheck, totalDoses(r), r.weekOffsets)
        if (due !== null && due <= checkNow) {
          // Skip alerting if the dose was already logged as TAKEN.
          const statusAtDue = scheduledDoses(r, entriesRef.current, due - 1000, due + 1000, checkNow)[0]?.status
          if (statusAtDue === 'TAKEN') continue
          const text = [r.label, r.doseAmount.trim() ? `${r.doseAmount} ${r.doseUnit}` : null].filter(Boolean).join(': ')
          fired.push(text)
          if ('Notification' in window && Notification.permission === 'granted') {
            try {
              new Notification('Injection reminder', { body: text, tag: r.id })
            } catch {
              /* some mobile browsers only allow notifications from a service worker */
            }
          }
        }
      }
      if (fired.length > 0) {
        messages.show(`Injection due: ${fired.join(' • ')}`)
      }
      lastCheck = checkNow
    }, 30_000)
    return () => window.clearInterval(id)
  }, [messages])

  const logDose: LogDoseAction = (request) => {
    tracker.startDraft({
      compound: request.compound,
      doseAmount: request.doseAmount,
      doseUnit: request.doseUnit,
      volumeMl: request.volumeMl,
      vialName: request.vialName ?? request.compound,
      vialDraws: request.vialDraws,
    })
    setLogSection('HISTORY')
    setDestination('LOG')
  }

  const addVial: AddVialAction = (name, totalMlInput, drawMl, frequency) => {
    tracker.setVialDraft({ name, totalMlInput, drawMlInput: trimNumber(drawMl), frequencyLabel: frequency.label })
    setDestination('VIALS')
  }

  const reloadAll = () => {
    stack.reload()
    peptide.reload()
    blend.reload()
    tracker.reload()
  }

  const [backupText, setBackupText] = useState<string | null>(null)

  const downloadBackup = (json: string) => {
    const url = URL.createObjectURL(new Blob([json], { type: 'application/json' }))
    const a = document.createElement('a')
    a.href = url
    a.download = backupFilename(Date.now())
    document.body.appendChild(a)
    a.click()
    a.remove()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  }

  const stageBackupText = (text: string): boolean => {
    const read = store.readBackup(text)
    if (read.ok) {
      const exportedAt = store.parseBackupExportedAt(text)
      setPendingRestore({ values: read.values, summary: store.summarizeBackup(read.values, exportedAt) })
      return true
    }
    messages.show(read.message)
    return false
  }

  const importBackup = async (file: File) => {
    try {
      stageBackupText(await file.text())
    } catch {
      messages.show("Couldn't open that file.")
    }
  }

  useEffect(() => {
    if (!menuOpen) return
    const items = menuRef.current?.querySelectorAll<HTMLButtonElement>('[role="menuitem"]')
    items?.[0]?.focus()
    const close = (e: MouseEvent | KeyboardEvent) => {
      if (e instanceof KeyboardEvent) {
        if (e.key === 'Escape') {
          e.preventDefault()
          setMenuOpen(false)
          menuBtnRef.current?.focus()
          return
        }
        if (e.key === 'Tab') {
          setMenuOpen(false)
          return
        }
        if (items && items.length > 0) {
          const list = Array.from(items)
          const idx = list.indexOf(document.activeElement as HTMLButtonElement)
          if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
            e.preventDefault()
            const next = (idx + (e.key === 'ArrowDown' ? 1 : -1) + list.length) % list.length
            list[next].focus()
          } else if (e.key === 'Home') {
            e.preventDefault()
            list[0].focus()
          } else if (e.key === 'End') {
            e.preventDefault()
            list[list.length - 1].focus()
          }
        }
        return
      }
      if ((e.target as HTMLElement).closest('.menu-wrap')) return
      setMenuOpen(false)
    }
    document.addEventListener('mousedown', close)
    document.addEventListener('keydown', close)
    return () => {
      document.removeEventListener('mousedown', close)
      document.removeEventListener('keydown', close)
    }
  }, [menuOpen])

  const themeLabel = dark ? 'Switch to light theme' : 'Switch to dark theme'

  return (
    <div className="app">
      <header className="top-bar">
        <Logo />
        <div className="title-block">
          <h1>GearCalc</h1>
          <p className="byline">
            by{' '}
            <span className="aba-wordmark">
              Apps<span>by</span>Adam
            </span>
          </p>
        </div>

        <nav className="top-nav" aria-label="Main">
          {DESTINATIONS.map((d) => {
            const badge = badgeFor(d.value)
            return (
              <button
                key={d.value}
                type="button"
                className={destination === d.value ? 'active' : ''}
                aria-current={destination === d.value ? 'page' : undefined}
                onClick={() => setDestination(d.value)}
              >
                <Icon name={d.icon} size={17} />
                <span>{d.label}</span>
                {badge > 0 && (
                  <span className="nav-badge" aria-label={`${badge} alert${badge === 1 ? '' : 's'}`}>
                    {badge > 9 ? '9+' : badge}
                  </span>
                )}
              </button>
            )
          })}
        </nav>

        <button
          type="button"
          className="icon-btn"
          aria-label={themeLabel}
          title={themeLabel}
          onClick={(e) => {
            const r = e.currentTarget.getBoundingClientRect()
            onThemeToggle(r.left + r.width / 2, r.top + r.height / 2)
          }}
        >
          <span key={dark ? 'sun' : 'moon'} className="theme-icon">
            <Icon name={dark ? 'sun' : 'moon'} />
          </span>
        </button>
        <div className="menu-wrap">
          <button
            ref={menuBtnRef}
            type="button"
            className="icon-btn"
            aria-label="More options"
            aria-haspopup="menu"
            aria-expanded={menuOpen}
            onClick={() => setMenuOpen(!menuOpen)}
          >
            <Icon name="more" />
          </button>
          {menuOpen && (
            <div ref={menuRef} className="menu" role="menu">
              <button
                type="button"
                role="menuitem"
                onClick={() => {
                  setMenuOpen(false)
                  setBackupText(store.buildBackup(store.currentValues(), Date.now()))
                }}
              >
                Export Backup
              </button>
              <button
                type="button"
                role="menuitem"
                onClick={() => {
                  setMenuOpen(false)
                  fileInput.current?.click()
                }}
              >
                Import Backup
              </button>
              <button
                type="button"
                role="menuitem"
                onClick={() => {
                  setMenuOpen(false)
                  setPasteText('')
                  setPasteOpen(true)
                }}
              >
                Paste Backup JSON
              </button>            </div>
          )}
          <input
            ref={fileInput}
            type="file"
            accept="application/json,.json"
            hidden
            onChange={(e) => {
              const file = e.target.files?.[0]
              e.target.value = ''
              if (file) importBackup(file)
            }}
          />
        </div>
      </header>

      <main className="content">
        {destination === 'CALCULATE' && (
          <div className={`calc-wrap ${modeDir > 0 ? 'slide-right' : modeDir < 0 ? 'slide-left' : ''}`}>
            <Segmented label="Calculator" idPrefix="calc" options={MODES} value={mode} onChange={setMode} />
            <div className="calc-panel" role="tabpanel" id={`calc-panel-${mode}`} aria-labelledby={`calc-tab-${mode}`}>
              {mode === 'STACK' && <StackScreen vm={stack} onLogDose={logDose} onAddVial={addVial} />}
              {mode === 'PEPTIDE' && <PeptideScreen vm={peptide} onLogDose={logDose} onAddVial={addVial} />}
              {mode === 'BLEND' && <BlendScreen vm={blend} onLogDose={logDose} onAddVial={addVial} />}
            </div>
          </div>
        )}
        {destination === 'LOG' && <LogScreen vm={tracker} section={logSection} onSectionChange={setLogSection} />}
        {destination === 'VIALS' && <VialsScreen vm={tracker} />}
      </main>

      <nav className="bottom-nav" aria-label="Main">
        {DESTINATIONS.map((d) => {
          const badge = badgeFor(d.value)
          return (
            <button
              key={d.value}
              type="button"
              className={destination === d.value ? 'active' : ''}
              aria-current={destination === d.value ? 'page' : undefined}
              onClick={() => setDestination(d.value)}
            >
              <span className="nav-pill">
                <Icon name={d.icon} />
                {badge > 0 && (
                  <span className="nav-badge" aria-label={`${badge} alert${badge === 1 ? '' : 's'}`}>
                    {badge > 9 ? '9+' : badge}
                  </span>
                )}
              </span>
              {d.label}
            </button>
          )
        })}
      </nav>

      {backupText !== null && (
        <Sheet title="Export Backup" onClose={() => setBackupText(null)}>
          <p className="muted small">
            Save this file somewhere safe. Import Backup on any device restores it, including the Android app.
          </p>
          <textarea className="backup-text" readOnly value={backupText} aria-label="Backup data" onFocus={(e) => e.target.select()} />
          <div className="row end">
            <button
              type="button"
              className="btn outlined"
              onClick={() => {
                navigator.clipboard
                  ?.writeText(backupText)
                  .then(() => messages.show('Backup copied'))
                  .catch(() => messages.show('Select the text and copy it instead.'))
              }}
            >
              Copy
            </button>
            <button type="button" className="btn filled" onClick={() => downloadBackup(backupText)}>
              Download file
            </button>
          </div>
        </Sheet>
      )}

      {pasteOpen && (
        <Sheet title="Paste Backup JSON" onClose={() => setPasteOpen(false)}>
          <p className="muted small">Paste the JSON copied from Export Backup on this device or the Android app.</p>
          <textarea
            className="backup-text"
            value={pasteText}
            onChange={(e) => setPasteText(e.target.value)}
            aria-label="Backup JSON to restore"
            placeholder='{"format": 1, "data": { ... }}'
            autoFocus
            data-autofocus=""
          />
          <div className="row end">
            <button type="button" className="btn text" onClick={() => setPasteOpen(false)}>
              Cancel
            </button>
            <button
              type="button"
              className="btn filled"
              disabled={!pasteText.trim()}
              onClick={() => {
                if (stageBackupText(pasteText)) {
                  setPasteOpen(false)
                  setPasteText('')
                }
              }}
            >
              Preview & Restore
            </button>
          </div>
        </Sheet>
      )}

      {pendingRestore && (
        <ConfirmDialog
          title="Replace all data?"
          text="This replaces your presets, log, vials and reminders with the backup."
          confirmLabel="Replace"
          onCancel={() => setPendingRestore(null)}
          onConfirm={() => {
            const previous = store.currentValues()
            const ok = store.replaceAll(pendingRestore.values)
            if (!ok) onStorageError()
            reloadAll()
            setPendingRestore(null)
            let undone = false
            messages.offerUndo('Backup restored', () => {
              if (undone) return
              undone = true
              if (!store.replaceAll(previous)) onStorageError()
              reloadAll()
            })
          }}
        >
          <div className="backup-summary">
            {pendingRestore.summary.exportedAt != null && (
              <p className="muted tiny">Exported {formatDate(pendingRestore.summary.exportedAt)}</p>
            )}
            <div className="backup-counts">
              <span><strong>{pendingRestore.summary.presets}</strong> presets</span>
              <span><strong>{pendingRestore.summary.logEntries}</strong> log entries</span>
              <span><strong>{pendingRestore.summary.vials}</strong> vials</span>
              <span><strong>{pendingRestore.summary.reminders}</strong> reminders</span>
            </div>
          </div>
        </ConfirmDialog>
      )}
    </div>
  )
}

export function Root() {
  // Like the Android app, dark is the default; a saved choice wins.
  const [dark, setDark] = useState(() => store.loadDarkMode() ?? true)
  useEffect(() => {
    document.documentElement.dataset.theme = dark ? 'dark' : 'light'
    document.querySelector('meta[name="theme-color"]')?.setAttribute('content', dark ? '#0B0B0B' : '#EBE9E4')
  }, [dark])
  return (
    <MessagesProvider>
      <App
        dark={dark}
        onThemeToggle={(x, y) => {
          // The new theme spreads out from the button that was pressed.
          transition(
            'theme',
            () => {
              setDark(!dark)
              document.documentElement.dataset.theme = !dark ? 'dark' : 'light'
            },
            { '--vt-x': `${x}px`, '--vt-y': `${y}px` },
          )
          store.saveDarkMode(!dark)
        }}
      />
    </MessagesProvider>
  )
}
