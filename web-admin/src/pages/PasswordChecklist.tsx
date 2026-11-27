import { passwordRules } from '../supabase'

export default function PasswordChecklist({ password, confirm }: { password: string; confirm: string }) {
  const rules = passwordRules(password, confirm)
  const started = password.length > 0 || confirm.length > 0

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
