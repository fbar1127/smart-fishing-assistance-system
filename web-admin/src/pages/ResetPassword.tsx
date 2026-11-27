import { useState, type FormEvent } from 'react'
import { explainError, PASSWORD_HINT, supabase, validatePassword } from '../supabase'
import AuthShell, { PasswordField } from './AuthShell'
import PasswordChecklist, { ConfirmMatch } from './PasswordChecklist'

/** Shown only while the user holds the recovery session from the email link (App decides). */
export default function ResetPassword({ onDone }: { onDone: (changed: boolean) => void }) {
  const [password, setPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function submit(e: FormEvent) {
    e.preventDefault()
    setError('')
    const pwError = validatePassword(password, confirm)
    if (pwError) return setError(pwError)
    setBusy(true)
    const { error } = await supabase.auth.updateUser({ password })
    setBusy(false)
    if (error) return setError(explainError(error))
    onDone(true) // App signs out and goes back to login
  }

  return (
    <AuthShell title="Reset Password" subtitle={PASSWORD_HINT}>
      <form onSubmit={submit}>
        <PasswordField label="New password" value={password} onChange={setPassword} autoComplete="new-password" minLength={8} />
        <PasswordChecklist password={password} />
        <PasswordField label="Confirm new password" value={confirm} onChange={setConfirm} autoComplete="new-password" minLength={8} />
        <ConfirmMatch password={password} confirm={confirm} />
        {error && <div className="msg error" role="alert">{error}</div>}
        <button type="submit" className="block" disabled={busy}>{busy ? 'Saving…' : 'Save new password'}</button>
      </form>
      <div className="auth-back">
        <button type="button" className="link" onClick={() => onDone(false)}>Cancel and back to Login</button>
      </div>
    </AuthShell>
  )
}
