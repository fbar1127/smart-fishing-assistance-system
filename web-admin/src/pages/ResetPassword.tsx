import { useState, type FormEvent } from 'react'
import { explainError, supabase } from '../supabase'
import AuthShell, { PasswordField } from './AuthShell'

const MIN_LENGTH = 8

/** Shown only while the user holds the recovery session from the email link (App decides). */
export default function ResetPassword({ onDone }: { onDone: (changed: boolean) => void }) {
  const [password, setPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function submit(e: FormEvent) {
    e.preventDefault()
    setError('')
    if (password.length < MIN_LENGTH) return setError(`Use at least ${MIN_LENGTH} characters.`)
    if (password !== confirm) return setError('The two passwords are not the same.')
    setBusy(true)
    const { error } = await supabase.auth.updateUser({ password })
    setBusy(false)
    if (error) return setError(explainError(error))
    onDone(true) // App signs out and goes back to login
  }

  return (
    <AuthShell title="Reset Password" subtitle={`Choose a new password (at least ${MIN_LENGTH} characters).`}>
      <form onSubmit={submit}>
        <PasswordField label="New password" value={password} onChange={setPassword} autoComplete="new-password" minLength={MIN_LENGTH} />
        <PasswordField label="Confirm new password" value={confirm} onChange={setConfirm} autoComplete="new-password" minLength={MIN_LENGTH} />
        {error && <div className="msg error" role="alert">{error}</div>}
        <button type="submit" className="block" disabled={busy}>{busy ? 'Saving…' : 'Save new password'}</button>
      </form>
      <div className="auth-back">
        <button type="button" className="link" onClick={() => onDone(false)}>Cancel and back to Login</button>
      </div>
    </AuthShell>
  )
}
