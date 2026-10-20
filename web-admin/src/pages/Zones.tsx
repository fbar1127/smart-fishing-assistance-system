import { useEffect, useMemo, useState, type FormEvent } from 'react'
import { explainError, supabase } from '../supabase'
import { areaKm2, insidePar, LARGE_ZONE_KM2, PAR_MESSAGE, type ZoneGeometry } from '../geo'
import ZoneMap, { type ShapeMode } from './ZoneMap'

// Allowed values of zones.zone_type (check constraint in backend/supabase/schema.sql).
const zoneTypes = [
  { value: 'fish_sanctuary', label: 'Fish sanctuary' },
  { value: 'fishpen_belt', label: 'Fishpen belt' },
  { value: 'fishcage_belt', label: 'Fishcage belt' },
  { value: 'navigational_lane', label: 'Navigational lane' },
  { value: 'other', label: 'Other' },
] as const
type ZoneType = (typeof zoneTypes)[number]['value']
const typeLabel = (t: string) => zoneTypes.find((z) => z.value === t)?.label ?? t

// One row of the admin_zones view (backend/supabase/admin_portal.sql): a zone + its boundary as GeoJSON + who changed it.
type ZoneRow = {
  id: string
  name: string
  zone_type: ZoneType
  authority: string
  rule_text: string
  active_from: string | null
  active_to: string | null
  source_url: string | null
  is_active: boolean
  updated_at: string
  updated_by: string | null
  updated_by_email: string | null
  geometry: ZoneGeometry
}

type Form = {
  name: string
  zone_type: ZoneType
  authority: string
  rule_text: string
  active_from: string
  active_to: string
  source_url: string
}

const emptyForm: Form = { name: '', zone_type: 'fish_sanctuary', authority: '', rule_text: '', active_from: '', active_to: '', source_url: '' }

function toForm(z: ZoneRow): Form {
  return {
    name: z.name,
    zone_type: z.zone_type,
    authority: z.authority,
    rule_text: z.rule_text,
    active_from: z.active_from ?? '',
    active_to: z.active_to ?? '',
    source_url: z.source_url ?? '',
  }
}

function changedBy(z: ZoneRow): string {
  if (z.updated_by_email) return z.updated_by_email
  if (z.updated_by) return 'a removed admin'
  return 'Supabase dashboard / SQL Editor'
}

type Filter = 'active' | 'inactive' | 'all'
type Message = { kind: 'success' | 'error'; text: string } | null

export default function Zones() {
  const [rows, setRows] = useState<ZoneRow[]>([])
  const [loading, setLoading] = useState(true)
  const [loadError, setLoadError] = useState('')
  const [filter, setFilter] = useState<Filter>('all')

  // selected = the zone in the form; 'new' while drawing a new one; null = show the list.
  const [selectedId, setSelectedId] = useState<string | 'new' | null>(null)
  const [form, setForm] = useState<Form | null>(null)
  const [shape, setShape] = useState<ZoneGeometry | null>(null)
  const [shapeMode, setShapeMode] = useState<ShapeMode>('view')
  const [shapeKey, setShapeKey] = useState(0)
  const [focus, setFocus] = useState<{ shapes: ZoneGeometry[]; n: number } | null>(null)
  const [saving, setSaving] = useState(false)
  const [message, setMessage] = useState<Message>(null)

  const selected = rows.find((z) => z.id === selectedId) ?? null

  useEffect(() => {
    supabase
      .from('admin_zones')
      .select('*')
      .order('name')
      .then(({ data, error }) => {
        setLoading(false)
        if (error) return setLoadError(explainError(error))
        const zones = data as ZoneRow[]
        setRows(zones)
        // Start zoomed to the active zones (or all zones if none is active).
        const start = zones.filter((z) => z.is_active).length ? zones.filter((z) => z.is_active) : zones
        setFocus({ shapes: start.map((z) => z.geometry), n: 0 })
      })
  }, [])

  const shown = useMemo(
    () => rows.filter((z) => filter === 'all' || (filter === 'active') === z.is_active),
    [rows, filter],
  )

  const dirty =
    selectedId === 'new'
      ? true
      : selected && form
        ? JSON.stringify(toForm(selected)) !== JSON.stringify(form) || JSON.stringify(selected.geometry) !== JSON.stringify(shape)
        : false

  const area = shape ? areaKm2(shape) : 0

  function zoomTo(g: ZoneGeometry) {
    setFocus((f) => ({ shapes: [g], n: (f?.n ?? 0) + 1 }))
  }

  function restartShape(g: ZoneGeometry | null, mode: ShapeMode) {
    setShape(g)
    setShapeMode(mode)
    setShapeKey((k) => k + 1)
  }

  function canLeave() {
    return !dirty || confirm('Discard your unsaved changes?')
  }

  function open(z: ZoneRow) {
    if (z.id === selectedId) return zoomTo(z.geometry)
    if (!canLeave()) return
    setSelectedId(z.id)
    setForm(toForm(z))
    restartShape(z.geometry, 'view')
    zoomTo(z.geometry)
    setMessage(null)
  }

  function startNew() {
    if (!canLeave()) return
    setSelectedId('new')
    setForm(emptyForm)
    restartShape(null, 'draw')
    setMessage(null)
  }

  function close() {
    if (!canLeave()) return
    setSelectedId(null)
    setForm(null)
    restartShape(null, 'view')
    setMessage(null)
  }

  function undo() {
    if (selected) {
      setForm(toForm(selected))
      restartShape(selected.geometry, 'view')
    } else {
      setForm(emptyForm)
      restartShape(null, 'draw')
    }
    setMessage(null)
  }

  function onShapeChange(g: ZoneGeometry) {
    if (shapeMode === 'draw') restartShape(g, 'edit') // just finished drawing: let the admin adjust the points
    else setShape(g)
  }

  function set<K extends keyof Form>(key: K, value: Form[K]) {
    setForm((f) => (f ? { ...f, [key]: value } : f))
  }

  /** Reads one zone again from the database (after a save) and puts it in the list and the form. */
  async function reload(id: string) {
    const { data, error } = await supabase.from('admin_zones').select('*').eq('id', id).single()
    if (error) return setMessage({ kind: 'error', text: `Saved, but could not reload the zone: ${explainError(error)}` })
    const z = data as ZoneRow
    setRows((all) => (all.some((r) => r.id === z.id) ? all.map((r) => (r.id === z.id ? z : r)) : [...all, z].sort((a, b) => a.name.localeCompare(b.name))))
    return z
  }

  async function save(e: FormEvent) {
    e.preventDefault()
    if (!form) return
    const err = (text: string) => setMessage({ kind: 'error', text })
    if (!form.name.trim()) return err('Name is required.')
    if (!form.authority.trim()) return err('Authority is required (e.g. LLDA, BFAR, LGU).')
    if (!form.rule_text.trim()) return err('Rule text is required: it is what the fisher sees when inside the zone.')
    if (!shape) return err('Draw the zone on the map first.')
    // Quick check in the browser; the database (zones_par_check.sql) checks again and its message is shown below.
    if (!insidePar(shape)) return err(PAR_MESSAGE)
    if (form.active_from && form.active_to && form.active_to < form.active_from) return err('"Active to" is before "Active from".')
    if (area > LARGE_ZONE_KM2 && !confirm(`This zone is ${area.toFixed(0)} km², larger than ${LARGE_ZONE_KM2} km². Save it anyway?`)) return

    setSaving(true)
    setMessage(null)
    const { data, error } = await supabase.rpc('admin_upsert_zone', {
      p_id: selected ? selected.id : null,
      p_name: form.name.trim(),
      p_zone_type: form.zone_type,
      p_authority: form.authority.trim(),
      p_rule_text: form.rule_text.trim(),
      p_boundary: shape,
      p_active_from: form.active_from || null,
      p_active_to: form.active_to || null,
      p_source_url: form.source_url.trim(),
      p_is_active: selected ? selected.is_active : true,
    })
    if (error) {
      setSaving(false)
      return err(error.code === 'PGRST202' ? 'The database function admin_upsert_zone is missing: run backend/supabase/admin_portal.sql again.' : explainError(error))
    }
    const z = await reload(data as string)
    setSaving(false)
    if (!z) return
    setSelectedId(z.id)
    setForm(toForm(z))
    restartShape(z.geometry, 'view')
    setMessage({ kind: 'success', text: `Saved ${z.name}. Phones get the change on their next sync.` })
  }

  async function toggleActive() {
    if (!selected) return
    const next = !selected.is_active
    if (!next && !confirm(`Deactivate "${selected.name}"? Phones stop warning about it after their next sync.`)) return
    setSaving(true)
    setMessage(null)
    const { data, error } = await supabase.from('zones').update({ is_active: next }).eq('id', selected.id).select('id')
    if (error) {
      setSaving(false)
      return setMessage({ kind: 'error', text: explainError(error) })
    }
    // With Row Level Security a blocked update is not an error, it just changes 0 rows.
    if (!data || data.length === 0) {
      setSaving(false)
      return setMessage({ kind: 'error', text: 'Nothing was saved: the database allowed 0 rows to change. Is this account in the admins table?' })
    }
    const z = await reload(selected.id)
    setSaving(false)
    if (z) setMessage({ kind: 'success', text: `${z.name} is now ${z.is_active ? 'active' : 'inactive'}. Phones get the change on their next sync.` })
  }

  return (
    <>
      <h1>Zones</h1>
      <div className="zones-layout">
        <section className="card map-card">
          <ZoneMap
            zones={rows}
            selectedId={selectedId}
            shape={shape}
            shapeMode={shapeMode}
            shapeKey={shapeKey}
            onShapeChange={onShapeChange}
            onSelect={(id) => { const z = rows.find((r) => r.id === id); if (z) open(z) }}
            focus={focus}
          />
        </section>

        <section className="card zone-panel">
          {form === null ? (
            <>
              <div className="toolbar">
                <select value={filter} onChange={(e) => setFilter(e.target.value as Filter)} aria-label="Show">
                  <option value="all">All zones</option>
                  <option value="active">Active</option>
                  <option value="inactive">Inactive</option>
                </select>
                <button onClick={startNew} disabled={loading || !!loadError}>New zone</button>
              </div>
              {loading && <p className="muted">Loading zones…</p>}
              {loadError && <div className="msg error">{loadError}</div>}
              {!loading && !loadError && (
                <>
                  <p className="muted small">{shown.length} of {rows.length} zones</p>
                  <div className="table-wrap">
                    <table>
                      <thead>
                        <tr><th>Name</th><th>Authority</th><th>Status</th><th>Updated</th></tr>
                      </thead>
                      <tbody>
                        {shown.map((z) => (
                          <tr key={z.id} onClick={() => open(z)}>
                            <td>{z.name}<div className="muted small">{typeLabel(z.zone_type)}</div></td>
                            <td>{z.authority}</td>
                            <td>{z.is_active ? <span className="tag green">active</span> : <span className="tag grey">inactive</span>}</td>
                            <td className="small">{new Date(z.updated_at).toLocaleDateString()}<div className="muted">{changedBy(z)}</div></td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </>
              )}
              <p className="note small">
                There is no delete button on purpose: phones only download zones that changed since their last sync,
                so they would never notice a deleted zone and would keep warning about it. To retire a zone, open it
                and click <b>Deactivate</b>.
              </p>
            </>
          ) : (
            <form onSubmit={save}>
              <button type="button" className="link" onClick={close}>← All zones</button>
              <h2>{selected ? 'Edit zone' : 'New zone'}</h2>

              <div className="shape-box">
                {shapeMode === 'draw' && (
                  <p className="small">Click on the map to place the corners. Click the first corner again to finish. Edges may not cross.</p>
                )}
                {shapeMode === 'edit' && (
                  <p className="small">Drag a corner to move it, drag a small middle marker to add a corner, right-click a corner to remove it.</p>
                )}
                {shape && <p className="small">Area: <b>{area < 1 ? `${(area * 100).toFixed(1)} ha` : `${area.toFixed(2)} km²`}</b></p>}
                {area > LARGE_ZONE_KM2 && (
                  <div className="msg warn">This zone is very large ({area.toFixed(0)} km², all of Laguna de Bay is about 900 km²). Check the shape.</div>
                )}
                <div className="actions">
                  {shapeMode === 'view' && shape && <button type="button" className="secondary" onClick={() => setShapeMode('edit')}>Edit shape</button>}
                  {shapeMode === 'edit' && <button type="button" className="secondary" onClick={() => setShapeMode('view')}>Done editing shape</button>}
                  {shape && <button type="button" className="secondary" onClick={() => zoomTo(shape)}>Zoom to zone</button>}
                  {!selected && shape && <button type="button" className="secondary" onClick={() => restartShape(null, 'draw')}>Redraw</button>}
                </div>
              </div>

              <label>Name<input value={form.name} onChange={(e) => set('name', e.target.value)} required /></label>
              <label>Zone type
                <select value={form.zone_type} onChange={(e) => set('zone_type', e.target.value as ZoneType)}>
                  {zoneTypes.map((t) => <option key={t.value} value={t.value}>{t.label}</option>)}
                </select>
              </label>
              <label>Authority<input value={form.authority} onChange={(e) => set('authority', e.target.value)} placeholder="LLDA, BFAR, LGU …" required /></label>
              <label>Rule text <span className="muted small">(shown to the fisher inside the zone)</span>
                <textarea rows={3} value={form.rule_text} onChange={(e) => set('rule_text', e.target.value)} required />
              </label>
              <div className="row">
                <label>Active from<input type="date" value={form.active_from} onChange={(e) => set('active_from', e.target.value)} /></label>
                <label>Active to<input type="date" value={form.active_to} onChange={(e) => set('active_to', e.target.value)} /></label>
              </div>
              <p className="muted small hint">Leave the dates empty for a zone that always applies.</p>
              <label>Source <span className="muted small">(official map or ordinance the boundary comes from)</span>
                <input value={form.source_url} onChange={(e) => set('source_url', e.target.value)} placeholder="https://…" />
              </label>

              {selected && (
                <p className="muted small">
                  {selected.is_active ? 'Active' : 'Inactive'} · last changed {new Date(selected.updated_at).toLocaleString()} by {changedBy(selected)}
                </p>
              )}
              {message && <div className={`msg ${message.kind}`}>{message.text}</div>}
              <div className="actions">
                <button type="submit" disabled={saving || !dirty || shapeMode === 'draw'}>{saving ? 'Saving…' : selected ? 'Save' : 'Create zone'}</button>
                <button type="button" className="secondary" disabled={saving || !dirty} onClick={undo}>Undo changes</button>
                {selected && (
                  <button type="button" className={selected.is_active ? 'danger' : 'secondary'} disabled={saving} onClick={toggleActive}>
                    {selected.is_active ? 'Deactivate' : 'Activate'}
                  </button>
                )}
              </div>
            </form>
          )}
        </section>
      </div>
    </>
  )
}
