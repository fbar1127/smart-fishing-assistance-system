import { createClient } from '@supabase/supabase-js'

// Read from web-admin/.env.local (not in Git). Only the publishable/anon key belongs here:
// it is safe in a browser because Row Level Security (backend/supabase/admin_portal.sql) decides what each user may do.
const url = import.meta.env.VITE_SUPABASE_URL as string | undefined
const key = import.meta.env.VITE_SUPABASE_ANON_KEY as string | undefined

export const configError =
  !url || !key ? 'Missing VITE_SUPABASE_URL or VITE_SUPABASE_ANON_KEY. Copy .env.example to .env.local, fill it in, and restart npm run dev.' : ''

export const supabase = createClient(url || 'http://localhost', key || 'missing')

/** Ephemeral client for creating another admin via signUp without replacing the current admin's session. */
export function createIsolatedAuthClient() {
  return createClient(url || 'http://localhost', key || 'missing', {
    auth: { persistSession: false, autoRefreshToken: false, detectSessionInUrl: false },
  })
}

/** Turns a Supabase error into a sentence an admin can act on. */
export function explainError(error: { message: string; code?: string }): string {
  if (error.code === '42501') return `Permission denied by Row Level Security. Is this account in the admins table? (${error.message})`
  if (error.code === '23514') return `A value is not allowed by the database (check constraint). (${error.message})`
  return error.message
}

export const PASSWORD_HINT = 'At least 8 characters with uppercase, lowercase, number, and special character.'

export interface PasswordRule {
  id: string
  label: string
  met: boolean
  error: string
}

/** Single source of truth for live password checklist and submit validation. */
export function passwordRules(password: string, confirm: string): PasswordRule[] {
  return [
    { id: 'len', label: 'At least 8 characters', met: password.length >= 8, error: 'Password must be at least 8 characters.' },
    { id: 'upper', label: 'One uppercase letter (A–Z)', met: /[A-Z]/.test(password), error: 'Password must include at least one uppercase letter.' },
    { id: 'lower', label: 'One lowercase letter (a–z)', met: /[a-z]/.test(password), error: 'Password must include at least one lowercase letter.' },
    { id: 'num', label: 'One number (0–9)', met: /[0-9]/.test(password), error: 'Password must include at least one number.' },
    { id: 'special', label: 'One special character (!@#$…)', met: /[^A-Za-z0-9]/.test(password), error: 'Password must include at least one special character.' },
    { id: 'match', label: 'Passwords match', met: password.length > 0 && password === confirm, error: 'The two passwords do not match.' },
  ]
}

/** Validates password strength and confirmation match; returns an error message or null if valid. */
export function validatePassword(password: string, confirm: string): string | null {
  return passwordRules(password, confirm).find((r) => !r.met)?.error ?? null
}
