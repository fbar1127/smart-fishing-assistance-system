import { useEffect, useMemo, useState, type FormEvent } from 'react'
import { explainError, supabase } from '../supabase'

// Conservation status (species_conservation.sql). Every species starts as not_set; admins set it only with a source.
type Conservation = 'not_set' | 'vulnerable' | 'endangered' | 'critically_endangered'
const conservationLabels: Record<Conservation, string> = {
  not_set: 'Not Listed',
  vulnerable: 'Vulnerable',
  endangered: 'Endangered',
  critically_endangered: 'Critically endangered',
}

// One row of the species table (backend/supabase/schema.sql). id = species.json "index", never the labels.txt line.
type SpeciesRow = {
  id: number
  common_name: string
  scientific_name: string | null
  local_names: string[] | null
  description: string | null
  habitat: string | null
  average_size: string | null
  advisory_type: 'none' | 'invasive'
  advisory_text: string | null
  source: string | null
  conservation_status: Conservation
  conservation_note: string | null
  conservation_source: string | null
  updated_at: string
}

// The editor works on plain strings; local names are typed comma-separated.
type Form = {
  common_name: string
  scientific_name: string
  local_names: string
  description: string
  habitat: string
  average_size: string
  advisory_type: 'none' | 'invasive'
  advisory_text: string
  source: string
  conservation_status: Conservation
  conservation_note: string
  conservation_source: string
}

const columns = 'id,common_name,scientific_name,local_names,description,habitat,average_size,advisory_type,advisory_text,source,conservation_status,conservation_note,conservation_source,updated_at'

function toForm(s: SpeciesRow): Form {
  return {
    common_name: s.common_name,
    scientific_name: s.scientific_name ?? '',
    local_names: (s.local_names ?? []).join(', '),
    description: s.description ?? '',
    habitat: s.habitat ?? '',
    average_size: s.average_size ?? '',
    advisory_type: s.advisory_type,
    advisory_text: s.advisory_text ?? '',
    source: s.source ?? '',
    conservation_status: s.conservation_status ?? 'not_set',
    conservation_note: s.conservation_note ?? '',
    conservation_source: s.conservation_source ?? '',
  }
}

type Message = { kind: 'success' | 'error'; text: string } | null

export default function Species() {
  const [rows, setRows] = useState<SpeciesRow[]>([])
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState('')
  const [search, setSearch] = useState('')
  const [selected, setSelected] = useState<SpeciesRow | null>(null)
  const [form, setForm] = useState<Form | null>(null)
  const [saving, setSaving] = useState(false)
  const [message, setMessage] = useState<Message>(null)

  useEffect(() => {
    supabase
      .from('species')
      .select(columns)
      .order('id')
      .then(({ data, error }) => {
        setLoading(false)
        if (error) setLoadError(explainError(error))
        else setRows(data as SpeciesRow[])
      })
  }, [])

  // Search by id, common name, scientific name or any local name.
  const shown = useMemo(() => {
    const q = search.trim().toLowerCase()
    if (!q) return rows
    return rows.filter((s) =>
      [String(s.id), s.common_name, s.scientific_name ?? '', ...(s.local_names ?? [])].some((v) => v.toLowerCase().includes(q)),
    )
  }, [rows, search])

  const dirty = selected && form ? JSON.stringify(toForm(selected)) !== JSON.stringify(form) : false

  function open(s: SpeciesRow) {
    if (dirty && !confirm('Discard your unsaved changes?')) return
    setSelected(s)
    setForm(toForm(s))
    setMessage(null)
  }

  function set<K extends keyof Form>(key: K, value: Form[K]) {
    setForm((f) => (f ? { ...f, [key]: value } : f))
  }

  async function save(e: FormEvent) {
    e.preventDefault()
    if (!selected || !form) return
    if (!form.common_name.trim()) return setMessage({ kind: 'error', text: 'Common name is required.' })
    if (form.conservation_status !== 'not_set' && !form.conservation_source.trim())
      return setMessage({ kind: 'error', text: 'A conservation status needs a source (e.g. IUCN Red List or BFAR order, with link).' })
    setSaving(true)
    setMessage(null)
    const { data, error } = await supabase
      .from('species')
      .update({
        common_name: form.common_name.trim(),
        scientific_name: form.scientific_name.trim(),
        local_names: form.local_names.split(',').map((n) => n.trim()).filter(Boolean),
        description: form.description.trim(),
        habitat: form.habitat.trim(),
        average_size: form.average_size.trim(),
        advisory_type: form.advisory_type,
        advisory_text: form.advisory_text.trim(),
        source: form.source.trim(),
        conservation_status: form.conservation_status,
        conservation_note: form.conservation_note.trim(),
        conservation_source: form.conservation_source.trim(),
      })
      .eq('id', selected.id)
      .select(columns)
    setSaving(false)
    if (error) return setMessage({ kind: 'error', text: explainError(error) })
    // With Row Level Security a blocked update is not an error, it just changes 0 rows.
    if (!data || data.length === 0)
      return setMessage({ kind: 'error', text: 'Nothing was saved: the database allowed 0 rows to change. Is this account in the admins table and admin_portal.sql run?' })
    const saved = data[0] as SpeciesRow
    setRows((all) => all.map((s) => (s.id === saved.id ? saved : s)))
    setSelected(saved)
    setForm(toForm(saved))
    setMessage({ kind: 'success', text: `Saved ${saved.common_name}. Phones get the change on their next sync.` })
  }

  const isOpen = Boolean(selected && form)

  function close() {
    setSelected(null)
    setForm(null)
    setMessage(null)
  }

  return (
    <>
      <h1>Species</h1>
      <div className={isOpen ? 'split' : 'split single'}>
        <section className="card list">
          <input className="search" placeholder="Search by id, name or local name…" value={search} onChange={(e) => setSearch(e.target.value)} />
          {loading && <p className="muted">Loading species…</p>}
          {loadError && <div className="msg error">{loadError}</div>}
          {!loading && !loadError && (
            <>
              <p className="muted small">
                {shown.length} of {rows.length} species{!isOpen && ' · Click a species to edit it'}
              </p>
              <div className="table-wrap">
                <table>
                  <thead>
                    <tr><th>ID</th><th>Common name</th><th>Scientific name</th><th>Advisory</th><th>Conservation</th></tr>
                  </thead>
                  <tbody>
                    {shown.map((s) => (
                      <tr key={s.id} className={selected?.id === s.id ? 'selected' : ''} onClick={() => (selected?.id === s.id ? close() : open(s))}>
                        <td>{s.id}</td>
                        <td>{s.common_name}</td>
                        <td><i>{s.scientific_name}</i></td>
                        <td>{s.advisory_type === 'invasive' ? <span className="tag red">invasive</span> : <span className="muted">none</span>}</td>
                        <td>{s.conservation_status && s.conservation_status !== 'not_set'
                          ? <span className="tag orange">{conservationLabels[s.conservation_status]}</span>
                          : <span className="muted">Not Listed</span>}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </>
          )}
        </section>

        {selected && form && (
          <section className="card editor">
            <form onSubmit={save}>
              <div className="editor-head">
                <h2>Edit species</h2>
                <button type="button" className="secondary small" onClick={close} aria-label="Close edit panel">✕ Close</button>
              </div>
              <label>ID (read-only)<input value={selected.id} readOnly disabled /></label>
              <label>Common name<input value={form.common_name} onChange={(e) => set('common_name', e.target.value)} required /></label>
              <label>Scientific name<input value={form.scientific_name} onChange={(e) => set('scientific_name', e.target.value)} /></label>
              <label>Local names <span className="muted small">(comma-separated)</span>
                <input value={form.local_names} onChange={(e) => set('local_names', e.target.value)} placeholder="bangus, ..." />
              </label>
              <label>Description<textarea rows={4} value={form.description} onChange={(e) => set('description', e.target.value)} /></label>
              <label>Habitat<textarea rows={2} value={form.habitat} onChange={(e) => set('habitat', e.target.value)} /></label>
              <label>Average size<input value={form.average_size} onChange={(e) => set('average_size', e.target.value)} /></label>
              <label>Advisory type
                <select value={form.advisory_type} onChange={(e) => set('advisory_type', e.target.value as Form['advisory_type'])}>
                  <option value="none">none</option>
                  <option value="invasive">invasive</option>
                </select>
              </label>
              <label>Advisory text<textarea rows={3} value={form.advisory_text} onChange={(e) => set('advisory_text', e.target.value)} /></label>
              <label>Conservation status
                <select value={form.conservation_status} onChange={(e) => set('conservation_status', e.target.value as Conservation)}>
                  {(Object.keys(conservationLabels) as Conservation[]).map((c) => (
                    <option key={c} value={c}>{conservationLabels[c]}</option>
                  ))}
                </select>
              </label>
              <label>Note for fishers <span className="muted small">(optional; the app shows a default warning if empty)</span>
                <textarea rows={2} value={form.conservation_note} onChange={(e) => set('conservation_note', e.target.value)} />
              </label>
              {form.conservation_status !== 'not_set' && (
                <label>Source (e.g. IUCN Red List or BFAR order, with link)
                  <input value={form.conservation_source} onChange={(e) => set('conservation_source', e.target.value)} required
                    placeholder="e.g. https://www.iucnredlist.org/species/..." />
                </label>
              )}
              <label>Source<input value={form.source} onChange={(e) => set('source', e.target.value)} placeholder="e.g. FishBase URL" /></label>
              <p className="muted small">Last updated {new Date(selected.updated_at).toLocaleString()}</p>
              {message && <div className={`msg ${message.kind}`}>{message.text}</div>}
              <div className="actions">
                <button type="submit" disabled={saving || !dirty}>{saving ? 'Saving…' : 'Save'}</button>
                <button type="button" className="secondary" disabled={saving || !dirty} onClick={() => { setForm(toForm(selected)); setMessage(null) }}>
                  Undo changes
                </button>
              </div>
            </form>
          </section>
        )}
      </div>
    </>
  )
}
