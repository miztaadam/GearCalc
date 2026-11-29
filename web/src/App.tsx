import { useEffect, useRef, useState } from 'react'
import * as store from './logic/storage'
import { nextOccurrence } from './logic/dose'
import { reminderFrequency, totalDoses } from './logic/tracking'
import { useBlend, usePeptide, useStack, useTracker } from './state'
import { BlendScreen, PeptideScreen, StackScreen, type AddVialAction, type LogDoseAction } from './screens/Calculators'
import { LogScreen, VialsScreen, type LogSection } from './screens/Tracker'
import { ConfirmDialog, Icon, Segmented, Sheet, useMessages, type IconName } from './ui'
import { trimNumber } from './logic/dose'
import { transition } from './motion'

type Destination = 'CALCULATE' | 'LOG' | 'VIALS'
type CalculatorMode = 'STACK' | 'PEPTIDE' | 'BLEND'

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

const Logo = () => (
  <svg className="logo" viewBox="0 0 32 32" aria-hidden="true">
    <g transform="rotate(-45 16 16)">
      <rect x="6.5" y="12" width="16" height="8" rx="2" fill="none" stroke="currentColor" strokeWidth="1.6" />
      <rect x="8" y="13.5" width="8" height="5" rx="1" fill="var(--primary)" />
      <path d="M1.5 16h5M22.5 16h6M28.5 12.5v7" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" />
    </g>
  </svg>
)

export default function App({ dark, onThemeToggle }: { dark: boolean; onThemeToggle: (x: number, y: number) => void }) {
  const messages = useMessages()
  const stack = useStack()
  const peptide = usePeptide()
  const blend = useBlend()
  const tracker = useTracker(stack.presets)

  const [destination, setDestinationState] = useState<Destination>(() =>
    readPref('gc-dest', ['CALCULATE', 'LOG', 'VIALS'], 'CALCULATE'),
  )
  const [mode, setModeState] = useState<CalculatorMode>(() => readPref('gc-mode', ['STACK', 'PEPTIDE', 'BLEND'], 'STACK'))
  const [modeDir, setModeDir] = useState(0)
  const [logSection, setLogSection] = useState<LogSection>('HISTORY')
  const [menuOpen, setMenuOpen] = useState(false)
  const [pendingRestore, setPendingRestore] = useState<Record<string, string> | null>(null)
  const fileInput = useRef<HTMLInputElement>(null)
  const menuRef = useRef<HTMLDivElement>(null)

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

  // Keep linked reminders in step with their presets.
  const { syncPresets } = tracker
  useEffect(() => {
    syncPresets(stack.presets)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [stack.presets])

  // Reminders only fire while this page is open: a browser tab can't wake itself up like an Android alarm.
  const remindersRef = useRef(tracker.reminders)
  remindersRef.current = tracker.reminders
  useEffect(() => {
    let lastCheck = Date.now()
    const id = window.setInterval(() => {
      const now = Date.now()
      for (const r of remindersRef.current) {
        const f = reminderFrequency(r)
        if (!r.enabled || !f) continue
        const due = nextOccurrence(r.startMillis, f.pinsPerWeek, lastCheck, totalDoses(r), r.weekOffsets)
        if (due !== null && due <= now) {
          const text = [r.label, r.doseAmount.trim() ? `${r.doseAmount} ${r.doseUnit}` : null].filter(Boolean).join(': ')
          messages.show(`Injection due: ${text}`)
          if ('Notification' in window && Notification.permission === 'granted') {
            try {
              new Notification('Injection reminder', { body: text, tag: r.id })
            } catch {
              /* some mobile browsers only allow notifications from a service worker */
            }
          }
        }
      }
      lastCheck = now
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
    a.download = 'dosage-backup.json'
    document.body.appendChild(a)
    a.click()
    a.remove()
    setTimeout(() => URL.revokeObjectURL(url), 1000)
  }

  const importBackup = async (file: File) => {
    try {
      const read = store.readBackup(await file.text())
      if (read.ok) setPendingRestore(read.values)
      else messages.show(read.message)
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
          setMenuOpen(false)
          return
        }
        if ((e.key === 'ArrowDown' || e.key === 'ArrowUp') && items && items.length > 0) {
          e.preventDefault()
          const list = Array.from(items)
          const idx = list.indexOf(document.activeElement as HTMLButtonElement)
          const next = (idx + (e.key === 'ArrowDown' ? 1 : -1) + list.length) % list.length
          list[next].focus()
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

  return (
    <div className="app">
      <header className="top-bar">
        <Logo />
        <h1>GearCalc</h1>
        <button
          className="icon-btn"
          aria-label="Toggle theme"
          title="Toggle theme"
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
                role="menuitem"
                onClick={() => {
                  setMenuOpen(false)
                  setBackupText(store.buildBackup(store.currentValues(), Date.now()))
                }}
              >
                Export Backup
              </button>
              <button
                role="menuitem"
                onClick={() => {
                  setMenuOpen(false)
                  fileInput.current?.click()
                }}
              >
                Import Backup
              </button>
            </div>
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
            <Segmented label="Calculator" options={MODES} value={mode} onChange={setMode} />
            {mode === 'STACK' && <StackScreen vm={stack} onLogDose={logDose} onAddVial={addVial} />}
            {mode === 'PEPTIDE' && <PeptideScreen vm={peptide} onLogDose={logDose} onAddVial={addVial} />}
            {mode === 'BLEND' && <BlendScreen vm={blend} onLogDose={logDose} onAddVial={addVial} />}
          </div>
        )}
        {destination === 'LOG' && <LogScreen vm={tracker} section={logSection} onSectionChange={setLogSection} />}
        {destination === 'VIALS' && <VialsScreen vm={tracker} />}
      </main>

      <nav className="bottom-nav" aria-label="Main">
        {DESTINATIONS.map((d) => (
          <button
            key={d.value}
            className={destination === d.value ? 'active' : ''}
            aria-current={destination === d.value ? 'page' : undefined}
            onClick={() => setDestination(d.value)}
          >
            <span className="nav-pill">
              <Icon name={d.icon} />
            </span>
            {d.label}
          </button>
        ))}
      </nav>

      {backupText !== null && (
        <Sheet title="Export Backup" onClose={() => setBackupText(null)}>
          <p className="muted small">
            Save this file somewhere safe. Import Backup on any device restores it, including the Android app.
          </p>
          <textarea className="backup-text" readOnly value={backupText} aria-label="Backup data" onFocus={(e) => e.target.select()} />
          <div className="row end">
            <button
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
            <button className="btn filled" onClick={() => downloadBackup(backupText)}>
              Download file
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
            store.replaceAll(pendingRestore)
            reloadAll()
            setPendingRestore(null)
            let undone = false
            messages.offerUndo('Backup restored', () => {
              if (undone) return
              undone = true
              store.replaceAll(previous)
              reloadAll()
            })
          }}
        />
      )}
    </div>
  )
}
