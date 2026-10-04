import { useState, type FormEvent } from 'react'
import { explainError, supabase } from '../supabase'

export default function Login({ error, setError }: { error: string; setError: (e: string) => void }) {
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError('')
    const { error } = await supabase.auth.signInWithPassword({ email: email.trim(), password })
    setBusy(false)
    if (error) setError(explainError(error))
    // On success App notices the new session and checks the admins table.
  }

  return (
    <div className="center">
      <form className="card login" onSubmit={submit}>
        <div className="brand dark">IsdaYou<span>Admin</span></div>
        <p className="muted small">Sign in to manage species, zones and advisories.</p>
        <label>
          Email
          <input type="email" autoComplete="username" value={email} onChange={(e) => setEmail(e.target.value)} required />
        </label>
        <label>
          Password
          <input type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} required />
        </label>
        {error && <div className="msg error">{error}</div>}
        <button type="submit" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
      </form>
    </div>
  )
}
