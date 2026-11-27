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
