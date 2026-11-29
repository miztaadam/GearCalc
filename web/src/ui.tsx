import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
  type CSSProperties,
  type ReactNode,
} from 'react'
import {
  EPSILON,
  fieldError,
  fixed,
  formatMark,
  formatVolume,
  readingWarnings,
  sanitizeDecimalInput,
  type SyringeOption,
  type SyringeReading,
} from './logic/dose'
import { reducedMotion } from './motion'

// ────────────────────────────────────────────────
// Icons (rounded strokes on a 24px grid; the syringe is Lucide's, ISC licence)
// ────────────────────────────────────────────────

const PATHS = {
  add: 'M12 5v14M5 12h14',
  close: 'M6 6l12 12M18 6L6 18',
  delete: 'M4 7h16M9 7V4.5h6V7M6.5 7l.8 12a2 2 0 002 1.9h5.4a2 2 0 002-1.9l.8-12M10 11v6M14 11v6',
  save: 'M5 3.5h10.5L20.5 8.5V19a1.5 1.5 0 01-1.5 1.5H5A1.5 1.5 0 013.5 19V5A1.5 1.5 0 015 3.5zM7.5 3.5v5h7M7.5 20.5v-6.5h9v6.5',
  bookmark: 'M7 3.5h10a1 1 0 011 1V20.5l-6-3.6-6 3.6V4.5a1 1 0 011-1z',
  more: 'M12 5h.01M12 12h.01M12 19h.01',
  left: 'M14.5 6l-6 6 6 6',
  right: 'M9.5 6l6 6-6 6',
  check: 'M5 12.5l4.5 4.5L19 7.5',
  calendar: 'M5.5 5h13A1.5 1.5 0 0120 6.5v12a1.5 1.5 0 01-1.5 1.5h-13A1.5 1.5 0 014 18.5v-12A1.5 1.5 0 015.5 5zM4 10h16M8 3v4M16 3v4',
  calculate: 'M18 2l4 4M17 7l3-3M19 9L8.7 19.3c-1 1-2.5 1-3.4 0l-.6-.6c-1-1-1-2.5 0-3.4L15 5M9 11l4 4M5 19l-3 3M14 4l6 6',
  science: 'M8 3h8M9.5 3v3.2c0 .5-.2 1-.5 1.4L8 8.8V19a2 2 0 002 2h4a2 2 0 002-2V8.8l-1-1.2c-.3-.4-.5-.9-.5-1.4V3M8 13.5h8',
  moon: 'M20 14.2A8 8 0 019.8 4a8 8 0 1010.2 10.2z',
  sun: 'M12 8a4 4 0 100 8 4 4 0 000-8zM12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4',
  bell: 'M6 16.5V11a6 6 0 0112 0v5.5l1.5 2h-15zM10 20.5a2 2 0 004 0',
} as const

export type IconName = keyof typeof PATHS

export const Icon = ({ name, size = 20 }: { name: IconName; size?: number }) => (
  <svg
    viewBox="0 0 24 24"
    width={size}
    height={size}
    aria-hidden="true"
    fill="none"
    stroke="currentColor"
    strokeWidth={name === 'more' ? 2.6 : 1.8}
    strokeLinecap="round"
    strokeLinejoin="round"
    className="icon"
  >
    <path d={PATHS[name]} />
  </svg>
)

// ────────────────────────────────────────────────
// Motion
// ────────────────────────────────────────────────

/**
 * Eases each number from where it is now to its new target. On first render it starts from zero,
 * so the syringe fills when a calculator opens. Skipped entirely under reduced motion.
 */
export function useTween(targets: number[], duration = 650): number[] {
  const [values, setValues] = useState<number[]>(() => (reducedMotion() ? targets : targets.map(() => 0)))
  const current = useRef(values)
  const key = targets.join('|')
  useEffect(() => {
    if (reducedMotion()) {
      current.current = targets
      setValues(targets)
      return
    }
    const origin = targets.map((_, i) => current.current[i] ?? 0)
    const start = performance.now()
    let frame = 0
    const step = (now: number) => {
      const t = Math.min(1, (now - start) / duration)
      const eased = 1 - Math.pow(1 - t, 4)
      const next = targets.map((v, i) => origin[i] + (v - origin[i]) * eased)
      current.current = next
      setValues(next)
      if (t < 1) frame = requestAnimationFrame(step)
    }
    frame = requestAnimationFrame(step)
    return () => cancelAnimationFrame(frame)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, duration])
  return values
}

/**
 * Like useTween but with a little mass: values overshoot slightly and settle, which is what makes
 * the plunger and the liquid in a vial read as physical. Not for numbers people have to read.
 */
export function useSpring(targets: number[], stiffness = 190, damping = 19): number[] {
  const [values, setValues] = useState<number[]>(() => (reducedMotion() ? targets : targets.map(() => 0)))
  const pos = useRef(values)
  const vel = useRef<number[]>([])
  const key = targets.join('|')
  useEffect(() => {
    if (reducedMotion()) {
      pos.current = targets
      setValues(targets)
      return
    }
    const scale = Math.max(1e-9, ...targets.map(Math.abs), ...pos.current.map(Math.abs))
    vel.current.length = targets.length
    let last = performance.now()
    let frame = 0
    const step = (now: number) => {
      const dt = Math.min(0.032, (now - last) / 1000) / 2
      last = now
      let moving = false
      const next = targets.map((target, i) => {
        let x = pos.current[i] ?? 0
        let v = vel.current[i] ?? 0
        for (let n = 0; n < 2; n++) {
          v += (stiffness * (target - x) - damping * v) * dt
          x += v * dt
        }
        if (Math.abs(target - x) > scale * 0.0008 || Math.abs(v) > scale * 0.008) moving = true
        else {
          x = target
          v = 0
        }
        vel.current[i] = v
        return x
      })
      pos.current = next
      setValues(next)
      if (moving) frame = requestAnimationFrame(step)
    }
    frame = requestAnimationFrame(step)
    return () => cancelAnimationFrame(frame)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, stiffness, damping])
  return values
}

// ────────────────────────────────────────────────
// Messages (snackbar with Undo)
// ────────────────────────────────────────────────

interface Snack {
  id: number
  message: string
  undo?: () => void
  leaving?: boolean
}

interface Messages {
  show: (message: string) => void
  offerUndo: (message: string, undo: () => void) => void
}

const MessagesContext = createContext<Messages | null>(null)

export function useMessages(): Messages {
  const m = useContext(MessagesContext)
  if (!m) throw new Error('No messages provider')
  return m
}

export function MessagesProvider({ children }: { children: ReactNode }) {
  const [snack, setSnack] = useState<Snack | null>(null)
  const timer = useRef<number | undefined>(undefined)
  const exitTimer = useRef<number | undefined>(undefined)
  const nextId = useRef(0)

  const dismiss = useCallback((id: number) => {
    window.clearTimeout(timer.current)
    window.clearTimeout(exitTimer.current)
    if (reducedMotion()) {
      setSnack((s) => (s?.id === id ? null : s))
      return
    }
    setSnack((s) => (s?.id === id ? { ...s, leaving: true } : s))
    exitTimer.current = window.setTimeout(() => {
      setSnack((s) => (s?.id === id ? null : s))
    }, 220)
  }, [])

  const push = useCallback(
    (message: string, undo?: () => void) => {
      window.clearTimeout(timer.current)
      window.clearTimeout(exitTimer.current)
      const id = ++nextId.current
      setSnack({ id, message, undo })
      timer.current = window.setTimeout(() => dismiss(id), undo ? 8000 : 4000)
    },
    [dismiss],
  )

  const value = useRef<Messages>({
    show: (m) => push(m),
    offerUndo: (m, u) => push(m, u),
  }).current

  return (
    <MessagesContext.Provider value={value}>
      {children}
      <div className="snackbar-host" aria-live="polite">
        {snack && (
          <div className={`snackbar ${snack.undo ? 'has-undo' : ''} ${snack.leaving ? 'leaving' : ''}`} key={snack.id}>
            <span>{snack.message}</span>
            {snack.undo && (
              <button
                className="btn text on-snack"
                onClick={() => {
                  snack.undo?.()
                  dismiss(snack.id)
                }}
              >
                Undo
              </button>
            )}
          </div>
        )}
      </div>
    </MessagesContext.Provider>
  )
}

export const WarningText = ({ children }: { children: ReactNode }) => (
  <p className="warning">{children}</p>
)

// ────────────────────────────────────────────────
// Inputs
// ────────────────────────────────────────────────

interface TextFieldProps {
  label: string
  value: string
  onChange: (v: string) => void
  className?: string
  error?: string | null
  showError?: boolean
  inputMode?: 'decimal' | 'text'
  autoFocus?: boolean
  placeholder?: string
}

export function TextField({ label, value, onChange, className, error, showError, inputMode, autoFocus, placeholder }: TextFieldProps) {
  const id = useId()
  const errId = showError && error ? `${id}-err` : undefined
  return (
    <div className={`field ${error ? 'has-error' : ''} ${className ?? ''}`}>
      <label htmlFor={id}>{label}</label>
      <input
        id={id}
        value={value}
        inputMode={inputMode}
        autoFocus={autoFocus}
        placeholder={placeholder}
        autoComplete="off"
        aria-invalid={error ? true : undefined}
        aria-describedby={errId}
        title={error ?? undefined}
        onChange={(e) => onChange(e.target.value)}
      />
      {showError && error && (
        <span id={errId} className="field-error">
          {error}
        </span>
      )}
    </div>
  )
}

/**
 * Bad input gets a red outline and the reason goes in the result bar, so errors never shift the
 * layout. Turn off flagEmpty for optional fields, or forms that start out blank.
 */
export function DecimalField({
  flagEmpty = true,
  showError = false,
  ...props
}: Omit<TextFieldProps, 'error' | 'inputMode'> & { flagEmpty?: boolean }) {
  const err = fieldError(props.value)
  const error = err && (flagEmpty || props.value !== '') ? err : null
  return (
    <TextField
      {...props}
      inputMode="decimal"
      error={error}
      showError={showError}
      onChange={(v) => props.onChange(sanitizeDecimalInput(v))}
    />
  )
}

interface SelectProps<T> {
  label: string
  value: T
  options: T[]
  optionLabel: (t: T) => string
  onChange: (t: T) => void
  className?: string
  selectedLabel?: (t: T) => string
}

export function Select<T>({ label, value, options, optionLabel, onChange, className, selectedLabel }: SelectProps<T>) {
  const id = useId()
  const index = options.indexOf(value)
  return (
    <div className={`field select ${className ?? ''}`}>
      <label htmlFor={id}>{label}</label>
      <select id={id} value={index} onChange={(e) => onChange(options[Number(e.target.value)])}>
        {index < 0 && <option value={-1}>{selectedLabel ? selectedLabel(value) : optionLabel(value)}</option>}
        {options.map((o, i) => (
          <option key={i} value={i}>
            {i === index && selectedLabel ? selectedLabel(o) : optionLabel(o)}
          </option>
        ))}
      </select>
    </div>
  )
}

const pad = (n: number) => String(n).padStart(2, '0')
const toDateInput = (ms: number) => {
  const d = new Date(ms)
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
}

/** Native date picker. Calls back with local midnight of the chosen day. */
export function DateField({ label, value, onChange, className }: { label: string; value: number; onChange: (ms: number) => void; className?: string }) {
  const id = useId()
  return (
    <div className={`field ${className ?? ''}`}>
      <label htmlFor={id}>{label}</label>
      <input
        id={id}
        type="date"
        value={toDateInput(value)}
        onChange={(e) => {
          const [y, m, d] = e.target.value.split('-').map(Number)
          if (y && m && d) onChange(new Date(y, m - 1, d).getTime())
        }}
      />
    </div>
  )
}

export function TimeField({
  label,
  hour,
  minute,
  onChange,
  className,
}: {
  label: string
  hour: number
  minute: number
  onChange: (hour: number, minute: number) => void
  className?: string
}) {
  const id = useId()
  return (
    <div className={`field ${className ?? ''}`}>
      <label htmlFor={id}>{label}</label>
      <input
        id={id}
        type="time"
        value={`${pad(hour)}:${pad(minute)}`}
        onChange={(e) => {
          const [h, m] = e.target.value.split(':').map(Number)
          if (Number.isFinite(h) && Number.isFinite(m)) onChange(h, m)
        }}
      />
    </div>
  )
}

export function Switch({ checked, onChange, label }: { checked: boolean; onChange: (v: boolean) => void; label: string }) {
  return (
    <button
      role="switch"
      aria-checked={checked}
      aria-label={label}
      className={`switch ${checked ? 'on' : ''}`}
      onClick={() => onChange(!checked)}
    >
      <span />
    </button>
  )
}

export function Segmented<T extends string>({
  options,
  value,
  onChange,
  label,
}: {
  options: { value: T; label: string }[]
  value: T
  onChange: (v: T) => void
  label: string
}) {
  const activeIndex = Math.max(0, options.findIndex((o) => o.value === value))
  const refs = useRef<(HTMLButtonElement | null)[]>([])
  const selectIndex = (nextIndex: number) => {
    const wrapped = (nextIndex + options.length) % options.length
    onChange(options[wrapped].value)
    refs.current[wrapped]?.focus()
  }
  return (
    <div
      className="segmented"
      role="tablist"
      aria-label={label}
      style={{ '--count': options.length, '--index': activeIndex } as CSSProperties}
    >
      <span className="seg-thumb" aria-hidden="true" />
      {options.map((o, i) => (
        <button
          key={o.value}
          ref={(el) => {
            refs.current[i] = el
          }}
          role="tab"
          tabIndex={o.value === value ? 0 : -1}
          aria-selected={o.value === value}
          className={o.value === value ? 'selected' : ''}
          onClick={() => onChange(o.value)}
          onKeyDown={(e) => {
            if (e.key === 'ArrowRight') {
              e.preventDefault()
              selectIndex(i + 1)
            } else if (e.key === 'ArrowLeft') {
              e.preventDefault()
              selectIndex(i - 1)
            } else if (e.key === 'Home') {
              e.preventDefault()
              selectIndex(0)
            } else if (e.key === 'End') {
              e.preventDefault()
              selectIndex(options.length - 1)
            }
          }}
        >
          {o.label}
        </button>
      ))}
    </div>
  )
}

// ────────────────────────────────────────────────
// Layout
// ────────────────────────────────────────────────

export const SectionCard = ({ title, children, className }: { title: string; children: ReactNode; className?: string }) => (
  <section className={`card ${className ?? ''}`}>
    <h2 className="card-title">{title}</h2>
    {children}
  </section>
)

/** An empty screen shows the empty object, says what goes here, and offers the way to add it. */
export const EmptyState = ({ art, title, children }: { art: ReactNode; title: string; children?: ReactNode }) => (
  <div className="empty-state">
    <div className="empty-art" aria-hidden="true">
      {art}
    </div>
    <p className="empty-title">{title}</p>
    {children}
  </div>
)

export const ColourDot = ({ color, size = 12 }: { color: string; size?: number }) => (
  <span className="dot" style={{ background: color, width: size, height: size }} />
)

export const IconButton = ({
  icon,
  label,
  onClick,
  danger,
}: {
  icon: IconName
  label: string
  onClick: () => void
  danger?: boolean
}) => (
  <button className={`icon-btn ${danger ? 'danger' : ''}`} aria-label={label} title={label} onClick={onClick}>
    <Icon name={icon} />
  </button>
)

const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })
const timeFormat = new Intl.DateTimeFormat(undefined, { timeStyle: 'short' })
export const formatDate = (ms: number) => dateFormat.format(new Date(ms))
export const formatTime = (ms: number) => timeFormat.format(new Date(ms))
export const hhmm = (hour: number, minute: number) => `${pad(hour)}:${pad(minute)}`

/** A modal sheet: slides up from the bottom on phones, centred on wider screens. */
export function Sheet({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null)
  const closeRef = useRef(onClose)
  closeRef.current = onClose
  useEffect(() => {
    const dialog = ref.current
    if (!dialog) return
    if (!dialog.open) dialog.showModal()
    const opened = performance.now()
    const onCancel = (e: Event) => {
      e.preventDefault()
      closeRef.current()
    }
    dialog.addEventListener('cancel', onCancel)
    return () => {
      dialog.removeEventListener('cancel', onCancel)
      // Whoever closes a sheet just unmounts it, so the exit animation plays on a copy left behind.
      if (reducedMotion() || performance.now() - opened < 150) return
      const body = dialog.firstElementChild
      if (!body) return
      const scrollTop = dialog.scrollTop
      const layer = document.createElement('div')
      layer.className = 'sheet-ghost'
      layer.setAttribute('aria-hidden', 'true')
      const panel = document.createElement('div')
      panel.className = 'sheet'
      const clone = body.cloneNode(true) as Element
      const srcControls = body.querySelectorAll('input, textarea, select')
      const dstControls = clone.querySelectorAll('input, textarea, select')
      srcControls.forEach((src, i) => {
        const dst = dstControls[i]
        if (src instanceof HTMLInputElement && dst instanceof HTMLInputElement) {
          dst.value = src.value
          dst.checked = src.checked
        } else if (src instanceof HTMLTextAreaElement && dst instanceof HTMLTextAreaElement) {
          dst.value = src.value
        } else if (src instanceof HTMLSelectElement && dst instanceof HTMLSelectElement) {
          dst.selectedIndex = src.selectedIndex
        }
      })
      panel.appendChild(clone)
      layer.appendChild(panel)
      document.body.appendChild(layer)
      panel.scrollTop = scrollTop
      window.setTimeout(() => layer.remove(), 260)
    }
  }, [])
  return (
    <dialog
      ref={ref}
      className="sheet"
      aria-label={title}
      onClick={(e) => {
        if (e.target === ref.current) onClose()
      }}
    >
      <div className="sheet-body">
        <div className="sheet-head">
          <h2>{title}</h2>
          <IconButton icon="close" label="Close" onClick={onClose} />
        </div>
        {children}
      </div>
    </dialog>
  )
}

export function ConfirmDialog({
  title,
  text,
  confirmLabel,
  onConfirm,
  onCancel,
}: {
  title: string
  text: string
  confirmLabel: string
  onConfirm: () => void
  onCancel: () => void
}) {
  return (
    <Sheet title={title} onClose={onCancel}>
      <p>{text}</p>
      <div className="row end">
        <button className="btn text" onClick={onCancel}>
          Cancel
        </button>
        <button className="btn filled" onClick={onConfirm}>
          {confirmLabel}
        </button>
      </div>
    </Sheet>
  )
}

// ────────────────────────────────────────────────
// Syringe graphic
// ────────────────────────────────────────────────

export interface SyringeSegment {
  volumeMl: number
  color: string
}

/**
 * The syringe to scale, needle on the left, each compound in its own colour. The plunger springs
 * to each new reading, and a marker above the barrel shows the nearest printed mark to pull to.
 */
export function SyringeGraphic({
  syringe,
  segments,
  markMl,
  compact,
}: {
  syringe: SyringeOption
  segments: SyringeSegment[]
  markMl?: number | null
  /** A slimmer barrel, for the bar pinned to the bottom of a phone screen. */
  compact?: boolean
}) {
  const uid = useId().replace(/[^a-zA-Z0-9_-]/g, '')
  const animated = useSpring(segments.map((s) => s.volumeMl))
  const W = 360
  const needleEnd = 18
  const barrelStart = 28
  const barrelEnd = 320
  const top = compact ? 10 : 13
  const h = compact ? 15 : 22
  const mid = top + h / 2
  const tick = compact ? 0.72 : 1
  const pxPerMl = (barrelEnd - barrelStart) / syringe.capacityMl
  const totalMl = segments.reduce((s, x) => s + x.volumeMl, 0)
  const isOver = totalMl > syringe.capacityMl + EPSILON
  const edge = isOver ? 'var(--error)' : 'var(--glass-edge)'
  const [markX] = useTween([
    markMl != null ? barrelStart + Math.min(markMl, syringe.capacityMl) * pxPerMl : barrelStart,
  ])

  let fillX = barrelStart
  let spaceLeft = syringe.capacityMl
  const rects = segments.map((s, i) => {
    const shown = Math.max(0, Math.min(animated[i] ?? 0, spaceLeft))
    const width = shown * pxPerMl
    const r = <rect key={i} x={fillX} y={top} width={width + 0.5} height={h} fill={s.color} />
    fillX += width
    spaceLeft -= shown
    return r
  })
  const stopper = Math.min(fillX, barrelEnd - 7)
  const filled = Math.max(0, fillX - barrelStart)

  const targetFillPx = Math.min(totalMl, syringe.capacityMl) * pxPerMl
  const { tickLines, labels } = useMemo(() => {
    const perMajor = Math.max(1, Math.round(syringe.majorMarkMl / syringe.markMl))
    const tickCount = Math.floor(syringe.capacityMl / syringe.markMl + EPSILON)
    const nextTicks: ReactNode[] = []
    const nextLabels: ReactNode[] = []
    for (let t = 0; t <= tickCount; t++) {
      const ml = t * syringe.markMl
      const x = barrelStart + ml * pxPerMl
      const major = t % perMajor === 0
      const half = !major && perMajor % 2 === 0 && t % (perMajor / 2) === 0
      nextTicks.push(
        <line
          key={t}
          x1={x}
          y1={top + h}
          x2={x}
          y2={top + h - (major ? 9 : half ? 6.5 : 4) * tick}
          strokeWidth={major ? 1.1 : 0.8}
        />,
      )
      if (major) {
        nextLabels.push(
          <text key={t} x={x} y={top + h + (compact ? 11.5 : 13)} textAnchor="middle" className="syringe-label">
            {syringe.isU100 ? fixed(ml * 100, 0) : fixed(ml, 1)}
          </text>,
        )
      }
    }
    return { tickLines: nextTicks, labels: nextLabels }
  }, [syringe, compact, top, h, tick, pxPerMl])

  return (
    <svg
      className={`syringe ${isOver ? 'over' : ''}`}
      viewBox={`0 0 ${W} ${top + h + (compact ? 14 : 17)}`}
      role="img"
      aria-label={`Syringe filled to ${formatVolume(totalMl, syringe)} of ${syringe.label}${isOver ? ', over capacity' : ''}`}
    >
      <defs>
        <clipPath id={`${uid}-bore`}>
          <rect x={barrelStart} y={top} width={barrelEnd - barrelStart} height={h} rx={5} />
        </clipPath>
        <clipPath id={`${uid}-wet`}>
          <rect x={barrelStart} y={top} width={filled} height={h} />
        </clipPath>
        <clipPath id={`${uid}-dry`}>
          <rect x={fillX} y={top} width={Math.max(0, barrelEnd - fillX)} height={h} />
        </clipPath>
        <linearGradient id={`${uid}-shade`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#fff" stopOpacity="0.5" />
          <stop offset="0.3" stopColor="#fff" stopOpacity="0.06" />
          <stop offset="0.72" stopColor="#000" stopOpacity="0.04" />
          <stop offset="1" stopColor="#000" stopOpacity="0.38" />
        </linearGradient>
        <linearGradient id={`${uid}-glass`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="var(--glass)" stopOpacity="0.95" />
          <stop offset="1" stopColor="var(--glass)" stopOpacity="0.4" />
        </linearGradient>
        <linearGradient id={`${uid}-rod`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="var(--rod-hi)" />
          <stop offset="1" stopColor="var(--rod-lo)" />
        </linearGradient>
        <linearGradient id={`${uid}-sheen`} x1="0" y1="0" x2="1" y2="0">
          <stop offset="0" stopColor="#fff" stopOpacity="0" />
          <stop offset="0.5" stopColor="#fff" stopOpacity="0.55" />
          <stop offset="1" stopColor="#fff" stopOpacity="0" />
        </linearGradient>
        <filter id={`${uid}-glow`} x="-20%" y="-120%" width="140%" height="340%">
          <feGaussianBlur stdDeviation="6" />
        </filter>
      </defs>

      {/* needle and hub */}
      <line x1={1} y1={mid} x2={needleEnd} y2={mid} stroke="var(--glass-edge)" strokeWidth={1.2} strokeLinecap="round" />
      <path d={`M${needleEnd} ${mid - 3} L${barrelStart} ${mid - h * 0.3} V${mid + h * 0.3} L${needleEnd} ${mid + 3} Z`} fill={`url(#${uid}-rod)`} />

      {/* plunger rod and thumb rest */}
      <rect x={stopper + 6} y={mid - 3} width={W - 6 - (stopper + 6)} height={6} rx={1.5} fill={`url(#${uid}-rod)`} />
      <rect x={W - 6} y={top - 4} width={5} height={h + 8} rx={2} fill={`url(#${uid}-rod)`} />

      {/* soft glow from the liquid */}
      <g filter={`url(#${uid}-glow)`} opacity="0.5">
        {rects}
      </g>

      {/* glass barrel */}
      <rect x={barrelStart} y={top} width={barrelEnd - barrelStart} height={h} rx={5} fill={`url(#${uid}-glass)`} />
      <g clipPath={`url(#${uid}-bore)`}>
        {rects}
        <rect x={barrelStart} y={top} width={filled} height={h} fill={`url(#${uid}-shade)`} />
        <g clipPath={`url(#${uid}-wet)`}>
          <rect
            key={totalMl}
            className="syringe-sheen"
            x={barrelStart - 50}
            y={top}
            width={50}
            height={h}
            fill={`url(#${uid}-sheen)`}
            style={{ '--travel': `${targetFillPx + 60}px` } as CSSProperties}
          />
        </g>
        <g clipPath={`url(#${uid}-wet)`} stroke="#000" strokeOpacity="0.5">
          {tickLines}
        </g>
        <g clipPath={`url(#${uid}-dry)`} stroke="var(--glass-tick)" strokeOpacity="0.9">
          {tickLines}
        </g>
        <rect x={stopper} y={top} width={7} height={h} rx={1.5} fill="var(--rubber)" />
        <line x1={stopper + 2.3} y1={top} x2={stopper + 2.3} y2={top + h} stroke="#000" strokeOpacity="0.4" strokeWidth={0.8} />
        <line x1={stopper + 4.7} y1={top} x2={stopper + 4.7} y2={top + h} stroke="#000" strokeOpacity="0.4" strokeWidth={0.8} />
      </g>
      {labels}
      <line x1={barrelStart + 6} y1={top + (compact ? 2.4 : 3)} x2={barrelEnd - 6} y2={top + (compact ? 2.4 : 3)} stroke="#fff" strokeOpacity="0.3" strokeWidth={1.4} strokeLinecap="round" />
      <rect x={barrelStart} y={top} width={barrelEnd - barrelStart} height={h} rx={5} fill="none" stroke={edge} strokeWidth={1.2} />
      <rect x={barrelEnd} y={top - (compact ? 3 : 5)} width={4} height={h + (compact ? 6 : 10)} rx={1.5} fill={edge} />

      {/* nearest printed mark */}
      {markMl != null && !isOver && (
        <path className="syringe-mark" d={`M${markX - 4.5} ${top - 9} h9 l-4.5 6.5 z`} />
      )}
    </svg>
  )
}

/** A glass vial with its liquid at the remaining level. The level springs when a draw is recorded. */
export function VialGraphic({ fraction, color, empty }: { fraction: number; color: string; empty?: boolean }) {
  const uid = useId().replace(/[^a-zA-Z0-9_-]/g, '')
  const [level] = useSpring([Math.max(0, Math.min(1, fraction))], 120, 13)
  const bottom = 81
  const full = 33
  const y = bottom - Math.max(0, Math.min(1.04, level)) * (bottom - full)
  const body = 'M14 11V19C14 25 4 25 4 33V75A6 6 0 0010 81H34A6 6 0 0040 75V33C40 25 30 25 30 19V11Z'
  return (
    <svg className="vial" viewBox="0 0 44 84" aria-hidden="true">
      <defs>
        <clipPath id={`${uid}-in`}>
          <path d={body} />
        </clipPath>
        <linearGradient id={`${uid}-liq`} x1="0" y1="0" x2="1" y2="0">
          <stop offset="0" stopColor="#fff" stopOpacity="0.35" />
          <stop offset="0.25" stopColor="#fff" stopOpacity="0" />
          <stop offset="0.8" stopColor="#000" stopOpacity="0" />
          <stop offset="1" stopColor="#000" stopOpacity="0.3" />
        </linearGradient>
        <linearGradient id={`${uid}-cap`} x1="0" y1="0" x2="1" y2="0">
          <stop offset="0" stopColor="var(--rod-lo)" />
          <stop offset="0.35" stopColor="var(--rod-hi)" />
          <stop offset="1" stopColor="var(--rod-lo)" />
        </linearGradient>
        <filter id={`${uid}-glow`} x="-60%" y="-30%" width="220%" height="160%">
          <feGaussianBlur stdDeviation="5" />
        </filter>
      </defs>
      {!empty && level > 0.01 && (
        <rect x={6} y={y} width={32} height={bottom - y} fill={color} opacity="0.4" filter={`url(#${uid}-glow)`} />
      )}
      <path d={body} fill="var(--glass)" fillOpacity="0.55" />
      {!empty && (
        <g clipPath={`url(#${uid}-in)`}>
          <rect x={0} y={y} width={44} height={bottom - y + 2} fill={color} />
          <rect x={0} y={y} width={44} height={bottom - y + 2} fill={`url(#${uid}-liq)`} />
          <ellipse key={fraction} className="vial-surface" cx={22} cy={y} rx={19} ry={2.6} fill="#fff" fillOpacity="0.4" />
        </g>
      )}
      <path d={body} fill="none" stroke="var(--glass-edge)" strokeWidth={1.2} />
      <line x1={8.5} y1={38} x2={8.5} y2={72} stroke="#fff" strokeOpacity="0.3" strokeWidth={1.6} strokeLinecap="round" />
      <rect x={11} y={3} width={22} height={9} rx={2} fill={`url(#${uid}-cap)`} />
      <rect x={17} y={3} width={10} height={2.4} rx={1} fill="var(--rubber)" />
    </svg>
  )
}

/** A number that counts to its new value instead of jumping. */
export function AnimatedNumber({ value, digits }: { value: number; digits: number }) {
  const [shown] = useTween([value])
  return <>{fixed(shown, digits)}</>
}

/** The pull-to number counts to each new reading in step with the syringe. */
function Readout({ reading, syringe }: { reading: SyringeReading; syringe: SyringeOption }) {
  const [shown] = useTween([reading.exactMl])
  return (
    <div className={`grow readout ${reading.overCapacity ? 'over' : ''}`} aria-hidden="true">
      <div className="result-volume">
        <span className="readout-num">{syringe.isU100 ? fixed(shown * 100, 1) : fixed(shown, 3)}</span>
        <span className="readout-unit">{syringe.isU100 ? 'u' : 'mL'}</span>
      </div>
      <div className="result-meta">
        <span className="readout-alt">{syringe.isU100 ? `${fixed(shown, 3)} mL` : 'Pull to this'}</span>
        <span className="muted small ellipsis">
          <span className="mark-key" />
          <span className="wide-only">nearest </span>mark {formatMark(reading.markMl, syringe)}
        </span>
      </div>
    </div>
  )
}

function useMediaQuery(query: string): boolean {
  const [matches, setMatches] = useState(() => typeof window.matchMedia === 'function' && window.matchMedia(query).matches)
  useEffect(() => {
    if (typeof window.matchMedia !== 'function') return
    const list = window.matchMedia(query)
    const update = () => setMatches(list.matches)
    update()
    list.addEventListener('change', update)
    return () => list.removeEventListener('change', update)
  }, [query])
  return matches
}

// ────────────────────────────────────────────────
// Result bar
// ────────────────────────────────────────────────

/** Pinned under each calculator, so the answer stays in view while the inputs above it change. */
export function ResultBar({
  syringe,
  reading,
  segments,
  problems,
  warnings,
  onLogDose,
}: {
  syringe: SyringeOption
  reading: SyringeReading | null
  segments: SyringeSegment[]
  problems: string[]
  warnings?: string[]
  onLogDose: () => void
}) {
  // Wide screens have a standing panel with room for the full-height syringe.
  const compact = !useMediaQuery('(min-width: 1040px)')
  const activeWarnings = reading === null ? [] : (warnings ?? readingWarnings(reading, syringe))
  return (
    <div className={`result-bar ${reading === null ? 'blocked' : ''}`}>
      <p className="sr-only" aria-live="polite">
        {reading === null
          ? `Can't calculate yet. ${problems[0] ?? ''}`
          : `Pull to ${formatVolume(reading.exactMl, syringe)}, nearest mark ${formatMark(reading.markMl, syringe)}`}
      </p>
      {reading === null ? (
        <>
          <SyringeGraphic syringe={syringe} segments={[]} compact={compact} />
          <div className="result-blocked" aria-hidden="true">
            <strong>Can't calculate yet</strong>
            <p className="small ellipsis">
              {problems[0] ?? ''}
              {problems.length > 1 ? ` (+${problems.length - 1} more)` : ''}
            </p>
          </div>
        </>
      ) : (
        <>
          <SyringeGraphic syringe={syringe} segments={segments} markMl={reading.markMl} compact={compact} />
          <div className="row center gap10 result-row">
            <Readout reading={reading} syringe={syringe} />
            <button className="btn filled log-btn" onClick={onLogDose}>
              Log Dose
            </button>
          </div>
          {activeWarnings.map((w) => (
            <WarningText key={w}>{w}</WarningText>
          ))}
        </>
      )}
    </div>
  )
}

// ────────────────────────────────────────────────
// Presets
// ────────────────────────────────────────────────

export interface PresetRow {
  name: string
  detail: string
}

export function PresetButtons({
  title,
  nameLabel,
  presets,
  unreadable,
  onSave,
  onLoad,
  onDelete,
  currentLasts,
}: {
  title: string
  nameLabel: string
  presets: PresetRow[]
  unreadable: number
  onSave: (name: string) => boolean
  onLoad: (name: string) => void
  onDelete: (name: string) => (() => void) | null
  currentLasts?: string | null
}) {
  const messages = useMessages()
  const [listOpen, setListOpen] = useState(false)
  const [naming, setNaming] = useState(false)
  const [confirmOverwrite, setConfirmOverwrite] = useState(false)
  const [name, setName] = useState('')

  const save = () => {
    messages.show(onSave(name) ? 'Preset saved' : "Couldn't save that preset.")
    setName('')
  }

  const submitName = () => {
    if (!name.trim()) return
    setNaming(false)
    if (presets.some((p) => p.name.toLowerCase() === name.trim().toLowerCase())) setConfirmOverwrite(true)
    else save()
  }

  return (
    <>
      <div className="row gap8">
        <button className="btn outlined grow" onClick={() => setListOpen(true)}>
          <Icon name="bookmark" size={18} /> Presets ({presets.length})
        </button>
        <button className="btn outlined grow" onClick={() => setNaming(true)}>
          <Icon name="save" size={18} /> Save Preset
        </button>
      </div>

      {listOpen && (
        <Sheet title={title} onClose={() => setListOpen(false)}>
          {unreadable > 0 && <WarningText>{unreadable} saved preset(s) couldn't be read and were skipped.</WarningText>}
          {presets.length === 0 && <p className="muted">Nothing saved yet.</p>}
          <ul className="list">
            {presets.map((p) => (
              <li key={p.name} className="list-item">
                <button
                  className="list-main"
                  onClick={() => {
                    onLoad(p.name)
                    setListOpen(false)
                  }}
                >
                  <span className="list-title">{p.name}</span>
                  <span className="list-sub">{p.detail}</span>
                </button>
                <IconButton
                  icon="delete"
                  danger
                  label={`Delete ${p.name}`}
                  onClick={() => {
                    const undo = onDelete(p.name)
                    if (undo) messages.offerUndo(`${p.name} deleted`, undo)
                  }}
                />
              </li>
            ))}
          </ul>
        </Sheet>
      )}

      {naming && (
        <Sheet
          title="Save Preset"
          onClose={() => {
            setNaming(false)
            setName('')
          }}
        >
          <form
            className="stack"
            onSubmit={(e) => {
              e.preventDefault()
              submitName()
            }}
          >
            <TextField label={nameLabel} value={name} onChange={setName} autoFocus />
            {currentLasts && <p className="muted small">{currentLasts}</p>}
            <div className="row end">
              <button
                type="button"
                className="btn text"
                onClick={() => {
                  setNaming(false)
                  setName('')
                }}
              >
                Cancel
              </button>
              <button type="submit" className="btn filled" disabled={!name.trim()}>
                Save
              </button>
            </div>
          </form>
        </Sheet>
      )}

      {confirmOverwrite && (
        <ConfirmDialog
          title="Replace preset?"
          text={`A preset called "${name.trim()}" already exists.`}
          confirmLabel="Replace"
          onConfirm={() => {
            setConfirmOverwrite(false)
            save()
          }}
          onCancel={() => {
            setConfirmOverwrite(false)
            setNaming(true)
          }}
        />
      )}
    </>
  )
}
