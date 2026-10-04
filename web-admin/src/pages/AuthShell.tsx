import { useState, type ReactNode } from 'react'
import { EyeIcon, EyeOffIcon, LockIcon, MailIcon } from '../icons'
import { navigate } from '../nav'

/** White card with the full logo on light blue, waves and a bangka along the bottom. Used by login, forgot and reset password. */
export default function AuthShell({ title, subtitle, children }: { title: string; subtitle: string; children: ReactNode }) {
  return (
    <div className="auth">
      <main className="card auth-card">
        <img className="auth-logo" src="/logo-full.png" alt="IsdaYou — Identify, Protect, Sustain" width="180" height="162" />
        <h1>{title}</h1>
        <p className="auth-sub">{subtitle}</p>
        {children}
      </main>
      <Waves />
    </div>
  )
}

/** In-app link to another portal address (no full page reload). */
export function AuthLink({ to, children, className }: { to: string; children: ReactNode; className?: string }) {
  return (
    <a href={to} className={className} onClick={(e) => { e.preventDefault(); navigate(to) }}>{children}</a>
  )
}

export function EmailField({ value, onChange }: { value: string; onChange: (v: string) => void }) {
  return (
    <label>
      Email
      <span className="field">
        <MailIcon />
        <input type="email" autoComplete="username" placeholder="name@example.com" value={value}
          onChange={(e) => onChange(e.target.value)} required />
      </span>
    </label>
  )
}

export function PasswordField({ label, value, onChange, autoComplete, minLength }: {
  label: string; value: string; onChange: (v: string) => void; autoComplete: string; minLength?: number
}) {
  const [show, setShow] = useState(false)
  return (
    <label>
      {label}
      <span className="field">
        <LockIcon />
        <input type={show ? 'text' : 'password'} autoComplete={autoComplete} value={value} minLength={minLength}
          onChange={(e) => onChange(e.target.value)} required />
        <button type="button" className="eye" onClick={() => setShow(!show)}
          aria-label={show ? 'Hide password' : 'Show password'} aria-pressed={show}>
          {show ? <EyeOffIcon /> : <EyeIcon />}
        </button>
      </span>
    </label>
  )
}

/** Lake waves (stretch to the screen width) and a small bangka (keeps its shape) riding the middle wave. */
function Waves() {
  return (
    <div className="waves" aria-hidden="true">
      <Bangka />
      <svg className="wave-layers" viewBox="0 0 1440 160" preserveAspectRatio="none">
        <path fill="#4CCBC6" fillOpacity="0.28"
          d="M0 62 C160 30 320 30 480 58 S800 92 960 62 S1280 26 1440 52 V160 H0 Z" />
        <path fill="#1E6BA8" fillOpacity="0.22"
          d="M0 92 C180 66 340 70 520 92 S860 118 1040 92 S1300 64 1440 84 V160 H0 Z" />
        <path fill="#143D6B" fillOpacity="0.16"
          d="M0 122 C200 104 380 110 560 124 S920 142 1100 124 S1340 104 1440 116 V160 H0 Z" />
      </svg>
    </div>
  )
}

/** Philippine outrigger boat: slim hull with raised ends, bamboo outrigger, small sail. */
function Bangka() {
  return (
    <svg className="bangka" viewBox="0 0 200 110" width="150" height="82">
      {/* sail and mast */}
      <path d="M100 18 V76" stroke="#143D6B" strokeWidth="3" strokeLinecap="round" />
      <path d="M104 22 L104 68 L146 68 Z" fill="#4CCBC6" />
      <path d="M96 30 L96 68 L70 68 Z" fill="#FFFFFF" stroke="#1E6BA8" strokeWidth="2" strokeLinejoin="round" />
      {/* outrigger arms (arched bamboo) reaching down to the float */}
      <path d="M58 76 C52 62 36 66 30 90 M142 76 C148 62 164 66 170 90" fill="none" stroke="#0B2E4A"
        strokeWidth="3" strokeLinecap="round" />
      {/* float (katig) */}
      <rect x="22" y="88" width="156" height="5" rx="2.5" fill="#0B2E4A" />
      {/* hull with upturned bow and stern */}
      <path d="M6 64 C14 70 22 74 40 78 L160 78 C178 74 186 70 196 60 L190 62 C178 70 168 72 150 72 L50 72 C32 72 20 70 6 64 Z"
        fill="#143D6B" />
      <path d="M40 78 L160 78 C152 88 140 92 128 92 L72 92 C60 92 48 88 40 78 Z" fill="#143D6B" />
      <path d="M44 81 L156 81" stroke="#0F9D8E" strokeWidth="3" strokeLinecap="round" />
    </svg>
  )
}
