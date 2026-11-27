import { useEffect, useMemo, useState, type FormEvent } from 'react'
import { explainError, supabase } from '../supabase'

// Allowed values of advisories.advisory_type (check constraint in backend/supabase/admin_portal.sql, Step 8c).
const advisoryTypes = [
  { value: 'closed_season', label: 'Closed season' },
  { value: 'size_limit', label: 'Size limit' },
  { value: 'gear_restriction', label: 'Gear restriction' },
  { value: 'invasive_species', label: 'Invasive species' },
  { value: 'general', label: 'General' },
] as const
type AdvisoryType = (typeof advisoryTypes)[number]['value']
const typeLabel = (t: string) => advisoryTypes.find((a) => a.value === t)?.label ?? t

// One row of the admin_advisories view (backend/supabase/admin_portal.sql): an advisory + who changed it.
type AdvisoryRow = {
  id: string
  title: string
  body: string
  advisory_type: AdvisoryType
  zone_id: string | null
  species_id: number | null
  valid_from: string | null
  valid_to: string | null
  authority: string
  source_url: string | null
  is_active: boolean
  updated_at: string
  updated_by: string | null
  updated_by_email: string | null
}

type SpeciesOption = { id: number; common_name: string }
type ZoneOption = { id: string; name: string; is_active: boolean }

// The form works on plain strings; '' = not set (no species / everywhere / no date).
type Form = {
  title: string
  body: string
  advisory_type: AdvisoryType
  species_id: string
  zone_id: string
  valid_from: string
  valid_to: string
  authority: string
  source_url: string
}

const emptyForm: Form = {
  title: '', body: '', advisory_type: 'general', species_id: '', zone_id: '',
  valid_from: '', valid_to: '', authority: '', source_url: '',
}

function toForm(a: AdvisoryRow): Form {
  return {
    title: a.title,
    body: a.body,
    advisory_type: a.advisory_type,
    species_id: a.species_id === null ? '' : String(a.species_id),
    zone_id: a.zone_id ?? '',
    valid_from: a.valid_from ?? '',
    valid_to: a.valid_to ?? '',
    authority: a.authority ?? '',
    source_url: a.source_url ?? '',
  }
}

function changedBy(a: AdvisoryRow): string {
  if (a.updated_by_email) return a.updated_by_email
  if (a.updated_by) return 'a removed admin'
  return 'Supabase dashboard / SQL Editor'
}

// Today as yyyy-mm-dd in the admin's own time zone (dates in the table have no time zone).
function today(): string {
  const d = new Date()
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

type Status = 'current' | 'upcoming' | 'expired' | 'inactive'
/** Both dates count as part of the advisory (valid_to = last day it applies). */
function statusOf(a: AdvisoryRow, now: string): Status {
  if (!a.is_active) return 'inactive'
  if (a.valid_to && a.valid_to < now) return 'expired'
  if (a.valid_from && a.valid_from > now) return 'upcoming'
  return 'current'
}
const statusTag: Record<Status, string> = { current: 'green', upcoming: 'blue', expired: 'grey', inactive: 'grey' }

function period(a: { valid_from: string | null; valid_to: string | null }): string {
  if (a.valid_from && a.valid_to) return `${a.valid_from} → ${a.valid_to}`
  if (a.valid_from) return `from ${a.valid_from}`
  if (a.valid_to) return `until ${a.valid_to}`
  return 'no end date'
}

type Filter = Status | 'all'
type Message = { kind: 'success' | 'error'; text: string } | null

export default function Advisories() {
  const [rows, setRows] = useState<AdvisoryRow[]>([])
  const [species, setSpecies] = useState<SpeciesOption[]>([])
  const [zones, setZones] = useState<ZoneOption[]>([])
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState('')
  const [filter, setFilter] = useState<Filter>('current')
  const [search, setSearch] = useState('')

  // selected = the advisory in the form; 'new' while creating one; null = nothing open.
  const [selectedId, setSelectedId] = useState<string | 'new' | null>(null)
  const [form, setForm] = useState<Form | null>(null)
  const [saving, setSaving] = useState(false)
  const [message, setMessage] = useState<Message>(null)

  const selected = rows.find((a) => a.id === selectedId) ?? null
  const now = today()

  useEffect(() => {
    Promise.all([
      supabase.from('admin_advisories').select('*').order('updated_at', { ascending: false }),
      supabase.from('species').select('id,common_name').order('id'),
      supabase.from('zones').select('id,name,is_active').order('name'),
    ]).then(([a, s, z]) => {
      setLoading(false)
      const error = a.error ?? s.error ?? z.error
      if (error) {
        // PGRST205 = the view does not exist yet
        return setLoadError(a.error?.code === 'PGRST205'
          ? 'The view admin_advisories is missing: run backend/supabase/admin_portal.sql again.'
          : explainError(error))
      }
      setRows(a.data as AdvisoryRow[])
      setSpecies(s.data as SpeciesOption[])
      setZones(z.data as ZoneOption[])
    })
  }, [])

  const speciesName = (id: number | null) => {
    if (id === null) return ''
    const s = species.find((x) => x.id === id)
    return s ? `${s.id} - ${s.common_name}` : `${id} - (unknown)`
  }
  const zoneName = (id: string | null) => (id === null ? 'Everywhere' : zones.find((z) => z.id === id)?.name ?? '(unknown zone)')

  // Filter by status, then search the title, species and zone.
  const q = search.trim().toLowerCase()
  const shown = rows.filter((a) => {
    if (filter !== 'all' && statusOf(a, now) !== filter) return false
    if (!q) return true
    return [a.title, speciesName(a.species_id), zoneName(a.zone_id)].some((v) => v.toLowerCase().includes(q))
  })

  const dirty =
    selectedId === 'new' ? JSON.stringify(form) !== JSON.stringify(emptyForm)
      : selected && form ? JSON.stringify(toForm(selected)) !== JSON.stringify(form)
        : false

  function canLeave() {
    return !dirty || confirm('Discard your unsaved changes?')
  }

  function open(a: AdvisoryRow) {
    if (a.id === selectedId || !canLeave()) return
    setSelectedId(a.id)
    setForm(toForm(a))
    setMessage(null)
  }

  function startNew() {
    if (!canLeave()) return
    setSelectedId('new')
    setForm(emptyForm)
    setMessage(null)
  }

  function close() {
    if (!canLeave()) return
    setSelectedId(null)
    setForm(null)
    setMessage(null)
  }

  function set<K extends keyof Form>(key: K, value: Form[K]) {
    setForm((f) => (f ? { ...f, [key]: value } : f))
  }

  /** Reads one advisory again from the database (after a save) and puts it in the list. */
  async function reload(id: string) {
    const { data, error } = await supabase.from('admin_advisories').select('*').eq('id', id).single()
    if (error) return setMessage({ kind: 'error', text: `Saved, but could not reload the advisory: ${explainError(error)}` })
    const a = data as AdvisoryRow
    setRows((all) => (all.some((r) => r.id === a.id) ? all.map((r) => (r.id === a.id ? a : r)) : [a, ...all]))
    return a
  }

  async function save(e: FormEvent) {
    e.preventDefault()
    if (!form) return
    const err = (text: string) => setMessage({ kind: 'error', text })
    if (!form.title.trim()) return err('Title is required.')
    if (!form.body.trim()) return err('The message for fishers is required.')
    if (!form.authority.trim()) return err('Issuing authority is required (e.g. BFAR, LLDA, LGU).')
    if (form.valid_from && form.valid_to && form.valid_to < form.valid_from) return err('"Valid to" is before "Valid from".')
    if (!form.source_url.trim() &&
        !confirm('No source given. Advisories must come from a real order or notice (e.g. a BFAR Fisheries Administrative Order). Save without a source anyway?')) return

    const values = {
      title: form.title.trim(),
      body: form.body.trim(),
      advisory_type: form.advisory_type,
      species_id: form.species_id === '' ? null : Number(form.species_id),
      zone_id: form.zone_id || null,
      valid_from: form.valid_from || null,
      valid_to: form.valid_to || null,
      authority: form.authority.trim(),
      source_url: form.source_url.trim(),
    }
    setSaving(true)
    setMessage(null)
    // updated_at and updated_by are filled by the database, so the phones download the change on their next sync.
    const { data, error } = selected
      ? await supabase.from('advisories').update(values).eq('id', selected.id).select('id')
      : await supabase.from('advisories').insert({ ...values, is_active: true }).select('id')
    if (error) {
      setSaving(false)
      // PGRST204 = a column is missing (admin_portal.sql Step 8c not run yet)
      return err(error.code === 'PGRST204' ? `A column is missing: run backend/supabase/admin_portal.sql again. (${error.message})` : explainError(error))
    }
    // With Row Level Security a blocked update is not an error, it just changes 0 rows.
    if (!data || data.length === 0) {
      setSaving(false)
      return err('Nothing was saved: the database allowed 0 rows to change. Is this account in the admins table?')
    }
    const a = await reload(data[0].id as string)
    setSaving(false)
    if (!a) return
    setSelectedId(a.id)
    setForm(toForm(a))
    setMessage({ kind: 'success', text: `Saved "${a.title}". Phones get the change on their next sync.` })
  }

  async function toggleActive() {
    if (!selected) return
    const next = !selected.is_active
    if (!next && !confirm(`Deactivate "${selected.title}"? Phones stop showing it after their next sync.`)) return
    setSaving(true)
    setMessage(null)
    const { data, error } = await supabase.from('advisories').update({ is_active: next }).eq('id', selected.id).select('id')
    if (error) {
      setSaving(false)
      return setMessage({ kind: 'error', text: explainError(error) })
    }
    if (!data || data.length === 0) {
      setSaving(false)
      return setMessage({ kind: 'error', text: 'Nothing was saved: the database allowed 0 rows to change. Is this account in the admins table?' })
    }
    const a = await reload(selected.id)
    setSaving(false)
    if (a) setMessage({ kind: 'success', text: `"${a.title}" is now ${a.is_active ? 'active' : 'inactive'}. Phones get the change on their next sync.` })
  }

  const counts = useMemo(() => {
    const c: Record<Filter, number> = { current: 0, upcoming: 0, expired: 0, inactive: 0, all: rows.length }
    rows.forEach((a) => c[statusOf(a, now)]++)
    return c
  }, [rows, now])

  return (
    <>
      <h1>Advisories</h1>
      <div className={form ? 'split' : 'split single'}>
        <section className="card list">
          <div className="toolbar">
            <select value={filter} onChange={(e) => setFilter(e.target.value as Filter)} aria-label="Show">
              <option value="current">Current ({counts.current})</option>
              <option value="upcoming">Upcoming ({counts.upcoming})</option>
              <option value="expired">Expired ({counts.expired})</option>
              <option value="inactive">Inactive ({counts.inactive})</option>
              <option value="all">All ({counts.all})</option>
            </select>
            <button onClick={startNew} disabled={loading || !!loadError}>New advisory</button>
          </div>
          <input className="search" placeholder="Search by title, species or zone…" value={search} onChange={(e) => setSearch(e.target.value)} />
          {loading && <p className="muted">Loading advisories…</p>}
          {loadError && <div className="msg error">{loadError}</div>}
          {!loading && !loadError && (
            <>
              <p className="muted small">
                {shown.length} of {rows.length} advisories{!form && ' · Click an advisory to edit it'}
              </p>
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr><th>Title</th><th>Applies to</th><th>Valid</th><th>Status</th><th>Updated</th></tr>
                  </thead>
                  <tbody>
                    {shown.map((a) => {
                      const st = statusOf(a, now)
                      return (
                        <tr key={a.id} className={selectedId === a.id ? 'selected' : ''} onClick={() => (selectedId === a.id ? close() : open(a))}>
                          <td>{a.title}<div className="muted small">{typeLabel(a.advisory_type)}{a.authority && ` · ${a.authority}`}</div></td>
                          <td className="small">{zoneName(a.zone_id)}{a.species_id !== null && <div className="muted">{speciesName(a.species_id)}</div>}</td>
                          <td className="small">{period(a)}</td>
                          <td><span className={`tag ${statusTag[st]}`}>{st}</span></td>
                          <td className="small">{new Date(a.updated_at).toLocaleDateString()}<div className="muted">{changedBy(a)}</div></td>
                        </tr>
                      )
                    })}
                  </tbody>
                </table>
              </div>
            </>
          )}
          <p className="note small">
            There is no delete button on purpose: phones only download advisories that changed since their last sync,
            so they would never notice a deleted one and would keep showing it. To retire an advisory, open it and
            click <b>Deactivate</b>.
          </p>
        </section>

        {form && (
          <section className="card editor">
            <form onSubmit={save}>
              <div className="editor-head">
                <h2>{selected ? 'Edit advisory' : 'New advisory'}</h2>
                <button type="button" className="secondary small" onClick={close} aria-label="Close edit panel">✕ Close</button>
              </div>

              <label>Title<input value={form.title} onChange={(e) => set('title', e.target.value)} required /></label>
              <label>Message for fishers <span className="muted small">(plain language: what is not allowed, where, and until when)</span>
                <textarea rows={4} value={form.body} onChange={(e) => set('body', e.target.value)} required />
              </label>
              <label>Type
                <select value={form.advisory_type} onChange={(e) => set('advisory_type', e.target.value as AdvisoryType)}>
                  {advisoryTypes.map((t) => <option key={t.value} value={t.value}>{t.label}</option>)}
                </select>
              </label>
              <label>Species <span className="muted small">(optional)</span>
                <select value={form.species_id} onChange={(e) => set('species_id', e.target.value)}>
                  <option value="">— No specific species —</option>
                  {species.map((s) => <option key={s.id} value={s.id}>{s.id} - {s.common_name}</option>)}
                </select>
              </label>
              <label>Zone <span className="muted small">(optional)</span>
                <select value={form.zone_id} onChange={(e) => set('zone_id', e.target.value)}>
                  <option value="">— Everywhere —</option>
                  {zones.map((z) => <option key={z.id} value={z.id}>{z.name}{z.is_active ? '' : ' (inactive zone)'}</option>)}
                </select>
              </label>
              <div className="row">
                <label>Valid from<input type="date" value={form.valid_from} onChange={(e) => set('valid_from', e.target.value)} /></label>
                <label>Valid to<input type="date" value={form.valid_to} min={form.valid_from || undefined} onChange={(e) => set('valid_to', e.target.value)} /></label>
              </div>
              <p className="muted small hint">Both days are included. Leave empty for no start / no end date.</p>
              <label>Issuing authority<input value={form.authority} onChange={(e) => set('authority', e.target.value)} placeholder="BFAR, LLDA, LGU …" required /></label>
              <label>Source <span className="muted small">(order number or link)</span>
                <input value={form.source_url} onChange={(e) => set('source_url', e.target.value)} placeholder="e.g. BFAR FAO No. … or https://…" />
              </label>
              {!form.source_url.trim() && (
                <div className="msg warn">Add a source. Only publish advisories that come from a real order or notice; never write a rule from memory.</div>
              )}

              {selected && (
                <p className="muted small">
                  <span className={`tag ${statusTag[statusOf(selected, now)]}`}>{statusOf(selected, now)}</span>{' '}
                  Last changed by {changedBy(selected)} on {new Date(selected.updated_at).toLocaleString()}
                </p>
              )}
              {message && <div className={`msg ${message.kind}`}>{message.text}</div>}
              <div className="actions">
                <button type="submit" disabled={saving || !dirty}>{saving ? 'Saving…' : selected ? 'Save' : 'Create advisory'}</button>
                <button type="button" className="secondary" disabled={saving || !dirty} onClick={() => { setForm(selected ? toForm(selected) : emptyForm); setMessage(null) }}>
                  Undo changes
                </button>
                {selected && (
                  <button type="button" className={selected.is_active ? 'danger' : 'secondary'} disabled={saving} onClick={toggleActive}>
                    {selected.is_active ? 'Deactivate' : 'Activate'}
                  </button>
                )}
              </div>
            </form>
          </section>
        )}
      </div>
    </>
  )
}
