import { createContext, useContext, useEffect, useRef, useState } from 'react'
import { reducedMotion } from './motion'

// ────────────────────────────────────────────────
// Motion hooks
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
// Messages context
// ────────────────────────────────────────────────

export interface Messages {
  show: (message: string) => void
  offerUndo: (message: string, undo: () => void) => void
}

export const MessagesContext = createContext<Messages | null>(null)
export const ActiveDialogContext = createContext<((el: HTMLDialogElement | null) => void) | null>(null)

export function useMessages(): Messages {
  const m = useContext(MessagesContext)
  if (!m) throw new Error('No messages provider')
  return m
}

// ────────────────────────────────────────────────
// Live clock & formatting
// ────────────────────────────────────────────────

/** Reactive current timestamp (updates every minute and on tab focus) so render stays pure. */
export function useNow(intervalMs = 60_000): number {
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const tick = () => setNow(Date.now())
    const id = window.setInterval(tick, intervalMs)
    const onVis = () => {
      if (document.visibilityState === 'visible') tick()
    }
    document.addEventListener('visibilitychange', onVis)
    return () => {
      window.clearInterval(id)
      document.removeEventListener('visibilitychange', onVis)
    }
  }, [intervalMs])
  return now
}

export const pad2 = (n: number) => String(n).padStart(2, '0')
const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium' })
const timeFormat = new Intl.DateTimeFormat(undefined, { timeStyle: 'short' })
export const formatDate = (ms: number) => dateFormat.format(new Date(ms))
export const formatTime = (ms: number) => timeFormat.format(new Date(ms))
export const hhmm = (hour: number, minute: number) => `${pad2(hour)}:${pad2(minute)}`
