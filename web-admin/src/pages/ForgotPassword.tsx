import { useState, type FormEvent } from 'react'
import { supabase } from '../supabase'
import { ArrowLeftIcon } from '../icons'
import AuthShell, { AuthLink, EmailField } from './AuthShell'

// The same message for every email, so this page does not tell anyone which emails are admin accounts.
const SENT = 'If this email belongs to an admin, a reset link was sent. Check your inbox (and spam folder).'

export default function ForgotPassword() {
  const [email, setEmail] = useState('')
  const [busy, setBusy] = useState(false)
  const [sent, setSent] = useState(false)
  const [error, setError] = useState('')

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBusy(true)
    setError('')
    // The link in the email opens /reset-password on this same site (localhost or Vercel).
    // That address must be in Supabase → Authentication → URL Configuration → Redirect URLs (see README).
    const { error } = await supabase.auth.resetPasswordForEmail(email.trim(), {
      redirectTo: `${window.location.origin}/reset-password`,
    })
    setBusy(false)
    // Only errors that say nothing about the email are shown: too many requests, or no connection.
    if (error?.status === 429) return setError('Too many reset requests. Wait a few minutes and try again.')
    if (error?.name === 'AuthRetryableFetchError') return setError('Could not reach the server. Check your internet connection.')
    setSent(true)
  }

  return (
    <AuthShell title="Forgot Password" subtitle="Enter your admin email and we will send you a reset link.">
      {sent ? (
        <div className="msg success" role="status">{SENT}</div>
      ) : (
        <form onSubmit={submit}>
          <EmailField value={email} onChange={setEmail} />
          {error && <div className="msg error" role="alert">{error}</div>}
          <button type="submit" className="block" disabled={busy}>{busy ? 'Sending…' : 'Send Reset Link'}</button>
        </form>
      )}
      <div className="auth-back">
        <AuthLink to="/" className="link-text"><ArrowLeftIcon /> Back to Login</AuthLink>
      </div>
    </AuthShell>
  )
}
