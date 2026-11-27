import { lazy, Suspense, useEffect, useState, type ReactNode } from 'react'
import type { Session } from '@supabase/supabase-js'
import { configError, explainError, supabase } from './supabase'
import { navigate } from './nav'
import { ChartIcon, FishIcon, LogoutIcon, MapIcon, MegaphoneIcon, PinIcon, UsersIcon } from './icons'
import Login from './pages/Login'
import ForgotPassword from './pages/ForgotPassword'
import ResetPassword from './pages/ResetPassword'
import Species from './pages/Species'
import Zones from './pages/Zones'
import Advisories from './pages/Advisories'
import Admins from './pages/Admins'

// Loaded only when opened: the chart library (recharts) is big and only these pages need it.
const Dashboard = lazy(() => import('./pages/Dashboard'))
const Hotspots = lazy(() => import('./pages/Hotspots'))

type Page = 'species' | 'zones' | 'advisories' | 'dashboard' | 'hotspots' | 'admins'
const pages: { id: Page; label: string; icon: ReactNode }[] = [
  { id: 'species', label: 'Species', icon: <FishIcon /> },
  { id: 'zones', label: 'Zones', icon: <MapIcon /> },
  { id: 'advisories', label: 'Advisories', icon: <MegaphoneIcon /> },
  { id: 'dashboard', label: 'Dashboard', icon: <ChartIcon /> },
  { id: 'hotspots', label: 'Catch hotspots', icon: <PinIcon /> },
  { id: 'admins', label: 'Admins', icon: <UsersIcon /> },
]

// Read once, before supabase-js removes it from the address bar: did the user arrive from a password reset email?
// The link looks like /reset-password#access_token=…&type=recovery, or #error=…&error_code=otp_expired when it is
// used up or too old. supabase-js signs the user in with that recovery session and fires PASSWORD_RECOVERY.
// (With the PKCE flow the link carries ?code=… instead; supabase-js uses the implicit flow by default.)
const linkParams = new URLSearchParams(window.location.hash.slice(1))
const openedFromResetLink = linkParams.get('type') === 'recovery' ||
  (window.location.pathname === '/reset-password' && new URLSearchParams(window.location.search).has('code'))
let resetLinkError = window.location.pathname === '/reset-password' && linkParams.has('error')
// Supabase falls back to the Site URL when /reset-password is not an allowed redirect: still show the reset page.
if (openedFromResetLink && window.location.pathname !== '/reset-password') {
  window.history.replaceState(null, '', '/reset-password' + window.location.hash)
}

export default function App() {
  // undefined = not known yet, null = signed out. Supabase remembers the session in the browser across reloads.
  const [session, setSession] = useState<Session | null | undefined>(undefined)
  const [isAdmin, setIsAdmin] = useState(false)
  const [loginError, setLoginError] = useState('')
  const [loginNotice, setLoginNotice] = useState('')
  const [page, setPage] = useState<Page>('species')
  const [path, setPath] = useState(window.location.pathname)
  // true while signed in with a recovery session: only the reset page is shown, never the admin pages.
  const [recovery, setRecovery] = useState(openedFromResetLink)

  useEffect(() => {
    const onPop = () => setPath(window.location.pathname)
    window.addEventListener('popstate', onPop)
    return () => window.removeEventListener('popstate', onPop)
  }, [])

  useEffect(() => {
    supabase.auth.getSession().then(({ data }) => setSession(data.session))
    const { data } = supabase.auth.onAuthStateChange((event, s) => {
      if (event === 'PASSWORD_RECOVERY') {
        setRecovery(true)
        navigate('/reset-password', true)
      }
      if (event === 'SIGNED_OUT') setRecovery(false)
      setSession(s)
    })
    return () => data.subscription.unsubscribe()
  }, [])

  // After every login: only users listed in the admins table may stay signed in.
  // Skipped for a recovery session: it can only change the password, then it is signed out.
  const userId = session?.user.id
  useEffect(() => {
    setIsAdmin(false)
    if (!userId || recovery) return
    setLoginNotice('') // "Password changed" is shown once, not again after a later log out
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
  }, [userId, recovery])

  // A recovery session only ever sees the reset page (also after the browser's back button).
  // /reset-password without one (typed in, bookmarked, or an expired link): back to login.
  const showReset = recovery && !!session
  useEffect(() => {
    if (session === undefined) return
    if (showReset) {
      if (path !== '/reset-password') navigate('/reset-password', true)
      return
    }
    if (path !== '/reset-password' && !recovery) return
    if (resetLinkError || recovery) {
      resetLinkError = false
      setLoginError('This reset link is invalid or has expired. Ask for a new one with "Forgot password?".')
    }
    setRecovery(false)
    navigate('/', true)
  }, [session, path, recovery, showReset])

  // Signed in: the forgot-password page makes no sense, go to the portal.
  useEffect(() => {
    if (session && path === '/forgot-password') navigate('/', true)
  }, [session, path])

  async function finishReset(changed: boolean) {
    setLoginError('')
    setLoginNotice(changed ? 'Password changed. Sign in with your new password.' : '')
    await supabase.auth.signOut() // SIGNED_OUT ends recovery first, so the admin pages never show
    navigate('/', true)
  }

  if (configError) return <div className="center"><div className="card msg error">{configError}</div></div>
  if (session === undefined) return <div className="center muted">Loading…</div>
  if (showReset) return <ResetPassword onDone={finishReset} />
  if (path === '/reset-password' || recovery) return <div className="center muted">Loading…</div> // redirect above
  if (session === null) {
    return path === '/forgot-password'
      ? <ForgotPassword />
      : <Login error={loginError} setError={setLoginError} notice={loginNotice} />
  }
  if (!isAdmin) return <div className="center muted">Checking admin rights…</div>

  return (
    <div className="layout">
      <aside className="sidebar">
        <div className="brand">
          <img src="/symbol-white.png" alt="" width="44" height="26" />
          <span>IsdaYou <small>Admin</small></span>
        </div>
        <nav aria-label="Admin pages">
          {pages.map((p) => (
            <button key={p.id} className={page === p.id ? 'active' : ''} aria-current={page === p.id ? 'page' : undefined}
              onClick={() => setPage(p.id)}>
              {p.icon}<span>{p.label}</span>
            </button>
          ))}
        </nav>
        <div className="account">
          <div className="small email" title={session.user.email}>{session.user.email}</div>
          <button className="secondary" onClick={() => supabase.auth.signOut()}><LogoutIcon /> Log out</button>
        </div>
      </aside>
      <main className="content">
        {page === 'species' ? <Species /> : page === 'zones' ? <Zones /> : page === 'advisories' ? <Advisories /> : page === 'admins' ? <Admins currentUserId={session.user.id} currentUserEmail={session.user.email ?? ''} /> : <Suspense fallback={<div className="muted">Loading…</div>}>{page === 'hotspots' ? <Hotspots /> : <Dashboard />}</Suspense>}
      </main>
    </div>
  )
}
