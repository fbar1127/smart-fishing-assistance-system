import { passwordRules } from '../supabase'

export default function PasswordChecklist({ password }: { password: string }) {
  const rules = passwordRules(password, '').filter((r) => r.id !== 'match')
  const started = password.length > 0

  return (
    <ul className="pw-rules" aria-label="Password requirements">
      {rules.map((r) => {
        const state = r.met ? 'met' : started ? 'unmet' : 'idle'
        return (
          <li key={r.id} className={`pw-rule ${state}`}>
            <span className="pw-icon" aria-hidden="true">{r.met ? '✓' : '✕'}</span>
            <span>{r.label}</span>
          </li>
        )
      })}
    </ul>
  )
}

export function ConfirmMatch({ password, confirm }: { password: string; confirm: string }) {
  const started = confirm.length > 0
  const matched = password.length > 0 && password === confirm
  const state = matched ? 'met' : started ? 'unmet' : 'idle'

  return (
    <div className="pw-rules" role="status" aria-live="polite">
      <div className={`pw-rule ${state}`}>
        <span className="pw-icon" aria-hidden="true">{matched ? '✓' : '✕'}</span>
        <span>{matched ? 'Passwords match' : started ? 'Passwords do not match' : 'Passwords must match'}</span>
      </div>
    </div>
  )
}
