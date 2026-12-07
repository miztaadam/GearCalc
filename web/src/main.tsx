import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { Root } from './App'
import { supportsViewTransitions } from './motion'
import '@fontsource-variable/instrument-sans/wght.css'
import '@fontsource/barlow-condensed/latin-500.css'
import '@fontsource/barlow-condensed/latin-600.css'
import './brand/tokens.css'
import './index.css'

if (!supportsViewTransitions()) document.documentElement.classList.add('no-vt')

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <Root />
  </StrictMode>,
)
