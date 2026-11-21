import { flushSync } from 'react-dom'

export const reducedMotion = () =>
  typeof window !== 'undefined' && typeof window.matchMedia === 'function' && window.matchMedia('(prefers-reduced-motion: reduce)').matches

type TransitionDocument = Document & {
  startViewTransition?: (update: () => void) => { finished: Promise<void>; ready: Promise<void> }
}

export const supportsViewTransitions = () =>
  typeof document !== 'undefined' && typeof (document as TransitionDocument).startViewTransition === 'function'

/**
 * Runs a state change inside a view transition when the browser has them, so the old and new
 * screens can animate against each other. `kind` picks the CSS that drives it; without support,
 * or under reduced motion, the change just happens.
 */
export function transition(kind: 'nav' | 'theme', update: () => void, vars: Record<string, string> = {}) {
  const doc = document as TransitionDocument
  if (!doc.startViewTransition || reducedMotion()) {
    update()
    return
  }
  const root = document.documentElement
  const cls = `vt-${kind}`
  root.classList.add(cls)
  for (const [k, v] of Object.entries(vars)) root.style.setProperty(k, v)
  const done = () => {
    root.classList.remove(cls)
    for (const k of Object.keys(vars)) root.style.removeProperty(k)
  }
  try {
    doc.startViewTransition(() => flushSync(update)).finished.then(done, done)
  } catch {
    done()
    update()
  }
}
