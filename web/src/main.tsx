import { StrictMode, useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App'
import { MessagesProvider } from './ui'
import { loadDarkMode, saveDarkMode } from './logic/storage'
import { supportsViewTransitions, transition } from './motion'
import '@fontsource-variable/instrument-sans/wght.css'
import '@fontsource/barlow-condensed/latin-500.css'
import '@fontsource/barlow-condensed/latin-600.css'
import './index.css'

function Root() {
  // Like the Android app, dark is the default; a saved choice wins.
  const [dark, setDark] = useState(() => loadDarkMode() ?? true)
  useEffect(() => {
    document.documentElement.dataset.theme = dark ? 'dark' : 'light'
    document.querySelector('meta[name="theme-color"]')?.setAttribute('content', dark ? '#0D161E' : '#EDF1F4')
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
          saveDarkMode(!dark)
        }}
      />
    </MessagesProvider>
  )
}

if (!supportsViewTransitions()) document.documentElement.classList.add('no-vt')

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <Root />
  </StrictMode>,
)
