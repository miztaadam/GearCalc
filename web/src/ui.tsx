import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useId,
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

// ────────────────────────────────────────────────
// Icons (Material Symbols paths)
// ────────────────────────────────────────────────

const PATHS = {
  add: 'M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z',
  close: 'M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z',
  delete: 'M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z',
  save: 'M17 3H5c-1.11 0-2 .9-2 2v14c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2V7l-4-4zm-5 16c-1.66 0-3-1.34-3-3s1.34-3 3-3 3 1.34 3 3-1.34 3-3 3zm3-10H5V5h10v4z',
  bookmark: 'M17 3H7c-1.1 0-1.99.9-1.99 2L5 21l7-3 7 3V5c0-1.1-.9-2-2-2z',
  more: 'M12 8c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm0 2c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm0 6c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z',
  left: 'M15.41 7.41L14 6l-6 6 6 6 1.41-1.41L10.83 12z',
  right: 'M10 6L8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z',
  check: 'M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z',
  calendar:
    'M19 4h-1V2h-2v2H8V2H6v2H5c-1.11 0-1.99.9-1.99 2L3 20a2 2 0 002 2h14c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zm0 16H5V10h14v10zM9 14H7v-2h2v2zm4 0h-2v-2h2v2zm4 0h-2v-2h2v2zm-8 4H7v-2h2v2zm4 0h-2v-2h2v2zm4 0h-2v-2h2v2z',
  calculate:
    'M19 3H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-5.97 4.06L14.09 6l1.41 1.41L16.91 6l1.06 1.06-1.41 1.41 1.41 1.41-1.06 1.06-1.41-1.4-1.41 1.41-1.06-1.06 1.41-1.41-1.41-1.42zm-6.78.66h5v1.5h-5v-1.5zM11.5 16h-2v2H8v-2H6v-1.5h2v-2h1.5v2h2V16zm6.5 1.25h-5v-1.5h5v1.5zm0-2.5h-5v-1.5h5v1.5z',
  science:
    'M19.8 18.4L14 10.67V6.5l1.35-1.69c.26-.33.03-.81-.39-.81H9.04c-.42 0-.65.48-.39.81L10 6.5v4.17L4.2 18.4c-.49.66-.02 1.6.8 1.6h14c.82 0 1.29-.94.8-1.6z',
  moon: 'M12 3a9 9 0 109 9c0-.46-.04-.92-.1-1.36a5.389 5.389 0 01-4.4 2.26 5.403 5.403 0 01-3.14-9.8c-.44-.06-.9-.1-1.36-.1z',
  sun: 'M12 7a5 5 0 100 10 5 5 0 000-10zM2 13h2a1 1 0 000-2H2a1 1 0 000 2zm18 0h2a1 1 0 000-2h-2a1 1 0 000 2zM11 2v2a1 1 0 002 0V2a1 1 0 00-2 0zm0 18v2a1 1 0 002 0v-2a1 1 0 00-2 0zM5.99 4.58a1 1 0 00-1.41 1.41l1.06 1.06a1 1 0 001.41-1.41L5.99 4.58zm12.37 12.37a1 1 0 00-1.41 1.41l1.06 1.06a1 1 0 001.41-1.41l-1.06-1.06zm1.06-10.96a1 1 0 00-1.41-1.41l-1.06 1.06a1 1 0 001.41 1.41l1.06-1.06zM7.05 18.36a1 1 0 00-1.41-1.41l-1.06 1.06a1 1 0 001.41 1.41l1.06-1.06z',
} as const

export type IconName = keyof typeof PATHS

export const Icon = ({ name, size = 20 }: { name: IconName; size?: number }) => (
  <svg viewBox="0 0 24 24" width={size} height={size} aria-hidden="true" fill="currentColor" className="icon">
    <path d={PATHS[name]} />
  </svg>
)

// ────────────────────────────────────────────────
// Motion
// ────────────────────────────────────────────────

const reducedMotion = () =>
  typeof window !== 'undefined' && typeof window.matchMedia === 'function' && window.matchMedia('(prefers-reduced-motion: reduce)').matches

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

// ────────────────────────────────────────────────
// Messages (snackbar with Undo)
// ────────────────────────────────────────────────

interface Snack {
  id: number
  message: string
  undo?: () => void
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

  const push = useCallback((message: string, undo?: () => void) => {
    window.clearTimeout(timer.current)
    const id = Date.now()
    setSnack({ id, message, undo })
    timer.current = window.setTimeout(() => setSnack((s) => (s?.id === id ? null : s)), undo ? 8000 : 4000)
  }, [])

  const value = useRef<Messages>({
    show: (m) => push(m),
    offerUndo: (m, u) => push(m, u),
  }).current

  return (
    <MessagesContext.Provider value={value}>
      {children}
      <div className="snackbar-host" aria-live="polite">
        {snack && (
          <div className="snackbar" key={snack.id}>
            <span>{snack.message}</span>
            {snack.undo && (
              <button
                className="btn text on-snack"
                onClick={() => {
                  snack.undo?.()
                  setSnack(null)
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
  inputMode?: 'decimal' | 'text'
  autoFocus?: boolean
  placeholder?: string
}

export function TextField({ label, value, onChange, className, error, inputMode, autoFocus, placeholder }: TextFieldProps) {
  const id = useId()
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
        title={error ?? undefined}
        onChange={(e) => onChange(e.target.value)}
      />
    </div>
  )
}

/**
 * Bad input gets a red outline and the reason goes in the result bar, so errors never shift the
 * layout. Turn off flagEmpty for optional fields, or forms that start out blank.
 */
export function DecimalField({
  flagEmpty = true,
  ...props
}: Omit<TextFieldProps, 'error' | 'inputMode'> & { flagEmpty?: boolean }) {
  const err = fieldError(props.value)
  const error = err && (flagEmpty || props.value !== '') ? err : null
  return (
    <TextField {...props} inputMode="decimal" error={error} onChange={(v) => props.onChange(sanitizeDecimalInput(v))} />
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
  return (
    <div
      className="segmented"
      role="tablist"
      aria-label={label}
      style={{ '--count': options.length, '--index': Math.max(0, options.findIndex((o) => o.value === value)) } as CSSProperties}
    >
      <span className="seg-thumb" aria-hidden="true" />
      {options.map((o) => (
        <button
          key={o.value}
          role="tab"
          aria-selected={o.value === value}
          className={o.value === value ? 'selected' : ''}
          onClick={() => onChange(o.value)}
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

export const EmptyMessage = ({ children }: { children: ReactNode }) => <p className="empty">{children}</p>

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
    const onCancel = (e: Event) => {
      e.preventDefault()
      closeRef.current()
    }
    dialog.addEventListener('cancel', onCancel)
    return () => dialog.removeEventListener('cancel', onCancel)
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
 * The syringe to scale, needle on the left, each compound in its own colour. The liquid and plunger
 * ease to each new reading so a change in the inputs is visible as a change in the draw.
 */
export function SyringeGraphic({ syringe, segments }: { syringe: SyringeOption; segments: SyringeSegment[] }) {
  const uid = useId().replace(/[^a-zA-Z0-9_-]/g, '')
  const animated = useTween(segments.map((s) => s.volumeMl))
  const W = 360
  const needleEnd = 16
  const barrelStart = 26
  const barrelEnd = 318
  const top = 7
  const h = 22
  const mid = top + h / 2
  const pxPerMl = (barrelEnd - barrelStart) / syringe.capacityMl
  const totalMl = segments.reduce((s, x) => s + x.volumeMl, 0)
  const isOver = totalMl > syringe.capacityMl + EPSILON
  const edge = isOver ? 'var(--error)' : 'var(--glass-edge)'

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

  const minor = syringe.majorMarkMl / 2
  const tickCount = Math.floor(syringe.capacityMl / minor + EPSILON)
  const ticks = Array.from({ length: tickCount + 1 }, (_, t) => {
    const ml = t * minor
    const major = t % 2 === 0
    const x = barrelStart + ml * pxPerMl
    return (
      <g key={t}>
        <line x1={x} y1={top + h} x2={x} y2={top + h - (major ? 7 : 4)} stroke="var(--glass-tick)" strokeWidth={1} />
        {major && (
          <text x={x} y={top + h + 13} textAnchor="middle" className="syringe-label">
            {syringe.isU100 ? fixed(ml * 100, 0) : fixed(ml, 1)}
          </text>
        )}
      </g>
    )
  })

  return (
    <svg
      className={`syringe ${isOver ? 'over' : ''}`}
      viewBox={`0 0 ${W} 46`}
      role="img"
      aria-label={`Syringe filled to ${formatVolume(totalMl, syringe)} of ${syringe.label}${isOver ? ', over capacity' : ''}`}
    >
      <defs>
        <clipPath id={`${uid}-bore`}>
          <rect x={barrelStart} y={top} width={barrelEnd - barrelStart} height={h} rx={5} />
        </clipPath>
        <linearGradient id={`${uid}-shade`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="#fff" stopOpacity="0.45" />
          <stop offset="0.35" stopColor="#fff" stopOpacity="0.05" />
          <stop offset="0.75" stopColor="#000" stopOpacity="0.05" />
          <stop offset="1" stopColor="#000" stopOpacity="0.35" />
        </linearGradient>
        <linearGradient id={`${uid}-glass`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="var(--glass)" stopOpacity="0.9" />
          <stop offset="1" stopColor="var(--glass)" stopOpacity="0.35" />
        </linearGradient>
        <linearGradient id={`${uid}-rod`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0" stopColor="var(--rod-hi)" />
          <stop offset="1" stopColor="var(--rod-lo)" />
        </linearGradient>
        <filter id={`${uid}-glow`} x="-20%" y="-100%" width="140%" height="300%">
          <feGaussianBlur stdDeviation="5" />
        </filter>
      </defs>

      {/* needle and hub */}
      <line x1={1} y1={mid} x2={needleEnd} y2={mid} stroke="var(--glass-edge)" strokeWidth={1.2} strokeLinecap="round" />
      <path d={`M${needleEnd} ${mid - 3.5} L${barrelStart} ${mid - 6} L${barrelStart} ${mid + 6} L${needleEnd} ${mid + 3.5} Z`} fill="var(--rod-lo)" />

      {/* plunger rod and thumb rest */}
      <rect x={stopper + 6} y={mid - 3} width={W - 6 - (stopper + 6)} height={6} rx={1.5} fill={`url(#${uid}-rod)`} />
      <rect x={W - 6} y={top - 3} width={5} height={h + 6} rx={2} fill={`url(#${uid}-rod)`} />

      {/* soft glow from the liquid */}
      <g filter={`url(#${uid}-glow)`} opacity="0.55">{rects}</g>

      {/* glass barrel */}
      <rect x={barrelStart} y={top} width={barrelEnd - barrelStart} height={h} rx={5} fill={`url(#${uid}-glass)`} />
      <g clipPath={`url(#${uid}-bore)`}>
        {rects}
        <rect x={barrelStart} y={top} width={Math.max(0, fillX - barrelStart)} height={h} fill={`url(#${uid}-shade)`} />
        <rect x={stopper} y={top} width={7} height={h} rx={1.5} fill="var(--rubber)" />
        <line x1={stopper + 2.3} y1={top} x2={stopper + 2.3} y2={top + h} stroke="#000" strokeOpacity="0.35" strokeWidth={0.8} />
        <line x1={stopper + 4.7} y1={top} x2={stopper + 4.7} y2={top + h} stroke="#000" strokeOpacity="0.35" strokeWidth={0.8} />
      </g>
      {ticks}
      <line x1={barrelStart + 6} y1={top + 3} x2={barrelEnd - 6} y2={top + 3} stroke="#fff" strokeOpacity="0.28" strokeWidth={1.4} strokeLinecap="round" />
      <rect x={barrelStart} y={top} width={barrelEnd - barrelStart} height={h} rx={5} fill="none" stroke={edge} strokeWidth={1.2} />
      {/* finger flange */}
      <rect x={barrelEnd} y={top - 5} width={4} height={h + 10} rx={1.5} fill={edge} />
    </svg>
  )
}

/** The pull-to number counts to each new reading in step with the syringe. */
function AnimatedVolume({ ml, syringe }: { ml: number; syringe: SyringeOption }) {
  const [shown] = useTween([ml])
  return <>{formatVolume(shown, syringe)}</>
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
  onLogDose,
}: {
  syringe: SyringeOption
  reading: SyringeReading | null
  segments: SyringeSegment[]
  problems: string[]
  onLogDose: () => void
}) {
  return (
    <div className={`result-bar ${reading === null ? 'blocked' : ''}`}>
      <p className="sr-only" aria-live="polite">
        {reading === null
          ? `Can't calculate yet. ${problems[0] ?? ''}`
          : `Pull to ${formatVolume(reading.exactMl, syringe)}, nearest mark ${formatMark(reading.markMl, syringe)}`}
      </p>
      {reading === null ? (
        <div className="result-blocked" aria-hidden="true">
          <strong>Can't calculate yet</strong>
          <p className="small ellipsis">
            {problems[0] ?? ''}
            {problems.length > 1 ? ` (+${problems.length - 1} more)` : ''}
          </p>
        </div>
      ) : (
        <>
          <SyringeGraphic syringe={syringe} segments={segments} />
          <div className="row center gap12">
            <div className="grow" aria-hidden="true">
              <div className="result-volume">
                <AnimatedVolume ml={reading.exactMl} syringe={syringe} />
              </div>
              <div className="muted small">Pull to this • nearest mark {formatMark(reading.markMl, syringe)}</div>
            </div>
            <button className="btn filled log-btn" onClick={onLogDose}>
              Log Dose
            </button>
          </div>
          {readingWarnings(reading, syringe).map((w) => (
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
        <button className="btn filled grow" onClick={() => setNaming(true)}>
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
