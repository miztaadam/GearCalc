import { StrictMode, useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App'
import { MessagesProvider } from './ui'
import { loadDarkMode, saveDarkMode } from './logic/storage'
import './index.css'

function Root() {
  // Like the Android app, dark is the default; a saved choice wins.
  const [dark, setDark] = useState(() => loadDarkMode() ?? true)
  useEffect(() => {
    document.documentElement.dataset.theme = dark ? 'dark' : 'light'
    document.querySelector('meta[name="theme-color"]')?.setAttribute('content', dark ? '#121214' : '#F5F6F7')
  }, [dark])
  return (
    <MessagesProvider>
      <App
        dark={dark}
        onThemeToggle={() => {
          setDark(!dark)
          saveDarkMode(!dark)
        }}
      />
    </MessagesProvider>
  )
}

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <Root />
  </StrictMode>,
)
