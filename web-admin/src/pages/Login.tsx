import { useState, type FormEvent } from 'react'
import { explainError, supabase } from '../supabase'
import AuthShell, { AuthLink, EmailField, PasswordField } from './AuthShell'

// No "Register" link on purpose: admins are added by an existing admin, public sign-up is off in Supabase.
export default function Login({ error, setError, notice }: { error: string; setError: (e: string) => void; notice: string }) {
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
    <AuthShell title="Welcome Back" subtitle="Sign in to your account">
      <form onSubmit={submit}>
        {notice && !error && <div className="msg success" role="status">{notice}</div>}
        <EmailField value={email} onChange={setEmail} />
        <PasswordField label="Password" value={password} onChange={setPassword} autoComplete="current-password" />
        <div className="auth-row">
          <AuthLink to="/forgot-password" className="link-text">Forgot password?</AuthLink>
        </div>
        {error && <div className="msg error" role="alert">{error}</div>}
        <button type="submit" className="block" disabled={busy}>{busy ? 'Signing in…' : 'Login'}</button>
      </form>
    </AuthShell>
  )
}
