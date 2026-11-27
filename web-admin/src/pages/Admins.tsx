import { useEffect, useState, type FormEvent } from 'react'
import { createIsolatedAuthClient, explainError, supabase, validatePassword } from '../supabase'
import PasswordChecklist, { ConfirmMatch } from './PasswordChecklist'

interface AdminRow {
  user_id: string
  email: string | null
  role: string
  created_at: string
}

export default function Admins({ currentUserId, currentUserEmail }: { currentUserId: string; currentUserEmail: string }) {
  const [rows, setRows] = useState<AdminRow[]>([])
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState('')

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [confirm, setConfirm] = useState('')
  const [currentPassword, setCurrentPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  const [removing, setRemoving] = useState<AdminRow | null>(null)
  const [removePassword, setRemovePassword] = useState('')
  const [removeBusy, setRemoveBusy] = useState(false)
  const [removeError, setRemoveError] = useState('')

  const amOwner = rows.some((r) => r.user_id === currentUserId && r.role === 'owner')

  async function load() {
    setLoading(true)
    setLoadError('')
    const { data, error } = await supabase
      .from('admins')
      .select('user_id, email, role, created_at')
      .order('created_at', { ascending: true })
    setLoading(false)
    if (error) return setLoadError(explainError(error))
    setRows((data ?? []) as AdminRow[])
  }

  useEffect(() => { void load() }, [])

  async function createAdmin(e: FormEvent) {
    e.preventDefault()
    setError('')
    setNotice('')
    const cleanEmail = email.trim().toLowerCase()
    if (!cleanEmail) return setError('Enter an email address.')
    const pwError = validatePassword(password, confirm)
    if (pwError) return setError(pwError)
    if (!currentPassword) return setError('Enter your current admin password to authorize this action.')
    if (!window.confirm(`Grant admin access to ${cleanEmail}?\n\nMake sure this email address is spelled correctly.`)) return

    setBusy(true)
    const isolated = createIsolatedAuthClient()
    const { error: reauthError } = await isolated.auth.signInWithPassword({
      email: currentUserEmail,
      password: currentPassword,
    })
    if (reauthError) {
      setBusy(false)
      return setError('Your current admin password is incorrect.')
    }

    const { data: signUpData, error: signUpError } = await isolated.auth.signUp({
      email: cleanEmail,
      password,
      options: { emailRedirectTo: window.location.origin },
    })

    // When Confirm Email is ON and the email already exists in auth.users, Supabase returns a user
    // with an empty identities array and an obfuscated id; pass null so the RPC looks up the real id.
    const existingAuthUser = signUpData.user?.identities?.length === 0
    const userId: string | null = existingAuthUser ? null : (signUpData.user?.id ?? null)
    if (signUpError && !signUpError.message.toLowerCase().includes('already registered')) {
      setBusy(false)
      if (signUpError.message.toLowerCase().includes('signups not allowed')) {
        return setError('Public sign-ups are currently disabled in Supabase Auth. Enable "Allow new users to sign up" in Supabase → Authentication → Providers → Email.')
      }
      return setError(explainError(signUpError))
    }

    const { error: rpcError } = await supabase.rpc('admin_add_admin', {
      p_email: cleanEmail,
      p_user_id: userId,
    })
    setBusy(false)
    if (rpcError) return setError(explainError(rpcError))

    setEmail('')
    setPassword('')
    setConfirm('')
    setCurrentPassword('')
    const needsConfirm = signUpData.user && !signUpData.session
    setNotice(
      needsConfirm
        ? `Admin account created for ${cleanEmail}. They should check their email to confirm before signing in.`
        : `Admin account created for ${cleanEmail}. They can now sign in to the portal.`
    )
    await load()
  }

  async function confirmRemove(e: FormEvent) {
    e.preventDefault()
    if (!removing) return
    setRemoveError('')
    setNotice('')
    if (!removePassword) return setRemoveError('Enter your current password to authorize removal.')

    setRemoveBusy(true)
    const isolated = createIsolatedAuthClient()
    const { error: reauthError } = await isolated.auth.signInWithPassword({
      email: currentUserEmail,
      password: removePassword,
    })
    if (reauthError) {
      setRemoveBusy(false)
      return setRemoveError('Your current password is incorrect.')
    }

    const { error } = await supabase.rpc('admin_remove_admin', { p_user_id: removing.user_id })
    setRemoveBusy(false)
    if (error) return setRemoveError(explainError(error))
    const label = removing.email || removing.user_id
    setRemoving(null)
    setRemovePassword('')
    setNotice(`Removed admin access for ${label}.`)
    await load()
  }

  return (
    <div className="page">
      <div className="page-head">
        <div>
          <h1>Admins</h1>
          <p className="muted">Only signed-in admins can create or remove other admin accounts.</p>
        </div>
      </div>

      <div className="grid-2" style={{ display: 'grid', gap: '1.25rem', gridTemplateColumns: 'repeat(auto-fit, minmax(300px, 1fr))', alignItems: 'start' }}>
        <section className="card">
          <h2>Create Admin Account</h2>
          <p className="muted small">Creates a Supabase Auth login and adds them to the portal&apos;s admins list.</p>
          <form onSubmit={createAdmin} style={{ marginTop: '1rem' }}>
            <label>
              <span>Email</span>
              <input type="email" required value={email} onChange={(e) => setEmail(e.target.value)} placeholder="new-admin@example.com" autoComplete="off" />
            </label>
            <label>
              <span>Password</span>
              <input type="password" required minLength={8} value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="new-password" />
            </label>
            <PasswordChecklist password={password} />
            <label>
              <span>Confirm password</span>
              <input type="password" required minLength={8} value={confirm} onChange={(e) => setConfirm(e.target.value)} autoComplete="new-password" />
            </label>
            <ConfirmMatch password={password} confirm={confirm} />
            <label>
              <span>Your current admin password</span>
              <input type="password" required value={currentPassword} onChange={(e) => setCurrentPassword(e.target.value)} placeholder="Verify your password to authorize" autoComplete="current-password" />
            </label>
            {error && <div className="msg error" role="alert">{error}</div>}
            {notice && <div className="msg success" role="status">{notice}</div>}
            <button type="submit" className="block" disabled={busy}>{busy ? 'Creating…' : 'Create Admin Account'}</button>
          </form>
        </section>

        <section className="card">
          <h2>Current Admins</h2>
          {loadError && <div className="msg error" role="alert">{loadError}</div>}
          {loading ? (
            <p className="muted">Loading…</p>
          ) : rows.length === 0 ? (
            <p className="muted">No admins found.</p>
          ) : (
            <div className="table-wrap">
              <table>
                <thead>
                  <tr><th>Email</th><th>Role</th><th>Added</th><th></th></tr>
                </thead>
                <tbody>
                  {rows.map((r) => (
                    <tr key={r.user_id} className="static">
                      <td>{r.email || <span className="muted">{r.user_id}</span>}</td>
                      <td>
                        <span className={`tag ${r.role === 'owner' ? 'blue' : 'grey'}`}>{r.role}</span>
                      </td>
                      <td className="small muted">{new Date(r.created_at).toLocaleDateString()}</td>
                      <td style={{ textAlign: 'right' }}>
                        {r.user_id === currentUserId ? (
                          <span className="small muted">You</span>
                        ) : r.role === 'owner' ? (
                          <span className="small muted">Protected</span>
                        ) : amOwner ? (
                          <button
                            type="button"
                            className="secondary small"
                            onClick={() => { setRemoving(r); setRemovePassword(''); setRemoveError('') }}
                          >
                            Remove
                          </button>
                        ) : (
                          <span className="small muted">—</span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {removing && (
            <form onSubmit={confirmRemove} style={{ marginTop: '1rem', paddingTop: '1rem', borderTop: '1px solid var(--border)' }}>
              <p className="small" style={{ marginBottom: '0.5rem' }}>
                Confirm removal of <b>{removing.email || removing.user_id}</b> by entering your current password:
              </p>
              <label>
                <span>Your current password</span>
                <input
                  type="password"
                  required
                  value={removePassword}
                  onChange={(e) => setRemovePassword(e.target.value)}
                  placeholder="Enter your password"
                  autoComplete="current-password"
                />
              </label>
              {removeError && <div className="msg error" role="alert">{removeError}</div>}
              <div className="actions">
                <button type="submit" className="danger" disabled={removeBusy}>{removeBusy ? 'Removing…' : 'Confirm Remove'}</button>
                <button type="button" className="secondary" disabled={removeBusy} onClick={() => { setRemoving(null); setRemovePassword(''); setRemoveError('') }}>
                  Cancel
                </button>
              </div>
            </form>
          )}
        </section>
      </div>
    </div>
  )
}
