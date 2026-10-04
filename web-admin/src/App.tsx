import { lazy, Suspense, useEffect, useState } from 'react'
import type { Session } from '@supabase/supabase-js'
import { configError, explainError, supabase } from './supabase'
import Login from './pages/Login'
import Species from './pages/Species'
import Zones from './pages/Zones'
import Advisories from './pages/Advisories'

// Loaded only when opened: the chart library (recharts) is big and only this page needs it.
const Dashboard = lazy(() => import('./pages/Dashboard'))

type Page = 'species' | 'zones' | 'advisories' | 'dashboard'
const pages: { id: Page; label: string }[] = [
  { id: 'species', label: 'Species' },
  { id: 'zones', label: 'Zones' },
  { id: 'advisories', label: 'Advisories' },
  { id: 'dashboard', label: 'Dashboard' },
]

export default function App() {
  // undefined = not known yet, null = signed out. Supabase remembers the session in the browser across reloads.
  const [session, setSession] = useState<Session | null | undefined>(undefined)
  const [isAdmin, setIsAdmin] = useState(false)
  const [loginError, setLoginError] = useState('')
  const [page, setPage] = useState<Page>('species')

  useEffect(() => {
    supabase.auth.getSession().then(({ data }) => setSession(data.session))
    const { data } = supabase.auth.onAuthStateChange((_event, s) => setSession(s))
    return () => data.subscription.unsubscribe()
  }, [])

  // After every login: only users listed in the admins table may stay signed in.
  const userId = session?.user.id
  useEffect(() => {
    setIsAdmin(false)
    if (!userId) return
    let current = true
    supabase
      .from('admins')
      .select('user_id')
      .eq('user_id', userId)
      .maybeSingle()
      .then(({ data, error }) => {
        if (!current) return
        if (data && !error) return setIsAdmin(true)
        setLoginError(error ? `Could not check admin rights: ${explainError(error)}` : 'Not an admin account')
        supabase.auth.signOut()
      })
    return () => { current = false }
  }, [userId])

  if (configError) return <div className="center"><div className="card msg error">{configError}</div></div>
  if (session === undefined) return <div className="center muted">Loading…</div>
  if (session === null) return <Login error={loginError} setError={setLoginError} />
  if (!isAdmin) return <div className="center muted">Checking admin rights…</div>

  return (
    <div className="layout">
      <aside className="sidebar">
        <div className="brand">IsdaYou<span>Admin</span></div>
        <nav>
          {pages.map((p) => (
            <button key={p.id} className={page === p.id ? 'active' : ''} onClick={() => setPage(p.id)}>
              {p.label}
            </button>
          ))}
        </nav>
        <div className="account">
          <div className="muted small" title={session.user.email}>{session.user.email}</div>
          <button className="secondary" onClick={() => supabase.auth.signOut()}>Log out</button>
        </div>
      </aside>
      <main className="content">
        {page === 'species' ? <Species /> : page === 'zones' ? <Zones /> : page === 'advisories' ? <Advisories /> : <Suspense fallback={<div className="muted">Loading…</div>}><Dashboard /></Suspense>}
      </main>
    </div>
  )
}
