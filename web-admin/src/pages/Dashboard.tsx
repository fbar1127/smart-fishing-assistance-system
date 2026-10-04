import { useEffect, useMemo, useState } from 'react'
import { Bar, BarChart, CartesianGrid, Line, LineChart, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { explainError, supabase } from '../supabase'
import { palette } from '../theme'
import DashboardMap, { type GridCell, type MapZone } from './DashboardMap'

// What admin_dashboard() returns (backend/supabase/dashboard.sql). Counts only: no device ids, no exact locations.
type Summary = { catches: number; fish: number; kg: number; identifications: number; not_sure_pct: number | null; devices: number }
type SpeciesCount = { species_id: number | null; species_name: string; catches: number; fish: number; kg: number }
type DayCount = { day: string; catches: number; fish: number }
type ZoneCatch = {
  zone_id: string; zone_name: string; authority: string | null
  species_id: number | null; species_name: string; day: string; catches: number; fish: number
}
type ModelWeek = { week: string; identifications: number; avg_confidence: number; not_sure_pct: number }
type ModelSpecies = { species_id: number | null; species_name: string; identifications: number; avg_confidence: number; not_sure_pct: number }
type DashboardData = {
  has_any: boolean
  summary: Summary
  per_species: SpeciesCount[]
  per_day: DayCount[]
  in_zones: ZoneCatch[]
  grid: GridCell[]
  model_weekly: ModelWeek[]
  model_species: ModelSpecies[]
}

type SpeciesOption = { id: number; common_name: string }
type ZoneRow = MapZone & { authority: string }

// TEST zones (bundled test areas such as the Cebu one): name or authority starts with "TEST". Same rule as dashboard.sql.
const isTest = (z: { name: string; authority: string }) => /^\s*test/i.test(z.name) || /^\s*test/i.test(z.authority)

// Dates as yyyy-mm-dd in the admin's own time zone (the database counts days in Philippine time).
function isoDate(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}
function daysAgo(n: number): string {
  const d = new Date()
  d.setDate(d.getDate() - n)
  return isoDate(d)
}
const shortDate = (s: string) => new Date(`${s}T00:00:00`).toLocaleDateString(undefined, { month: 'short', day: 'numeric' })
const fmt = (n: number) => n.toLocaleString()
const pct = (n: number | null) => (n === null ? '–' : `${n}%`)

// IsdaYou palette (theme.ts): one colour per chart, every chart shows one measure
const axisTick = { fontSize: 12, fill: palette.gray }

export default function Dashboard() {
  const [from, setFrom] = useState(daysAgo(29))
  const [to, setTo] = useState(daysAgo(0))
  const [speciesId, setSpeciesId] = useState('')
  const [hideTest, setHideTest] = useState(true)

  const [species, setSpecies] = useState<SpeciesOption[]>([])
  const [zones, setZones] = useState<ZoneRow[]>([])
  const [data, setData] = useState<DashboardData | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')        // from admin_dashboard()
  const [refError, setRefError] = useState('')  // from loading species / zones

  // Species for the filter and zones for the map: loaded once.
  useEffect(() => {
    supabase.from('species').select('id,common_name').order('common_name').then(({ data, error }) => {
      if (error) return setRefError(explainError(error))
      setSpecies(data as SpeciesOption[])
    })
    supabase.from('admin_zones').select('id,name,authority,is_active,geometry').order('name').then(({ data, error }) => {
      if (error) return setRefError(explainError(error))
      setZones(data as ZoneRow[])
    })
  }, [])

  // All counting happens in the database; the page only asks again when a filter changes.
  useEffect(() => {
    if (!from || !to) return
    let current = true
    setLoading(true)
    supabase
      .rpc('admin_dashboard', {
        p_from: from,
        p_to: to,
        p_species_id: speciesId === '' ? null : Number(speciesId),
        p_hide_test: hideTest,
      })
      .then(({ data, error }) => {
        if (!current) return
        setLoading(false)
        if (error) return setError(explainError(error))
        setError('')
        setData(data as DashboardData)
      })
    return () => { current = false }
  }, [from, to, speciesId, hideTest])

  const mapZones = useMemo(() => zones.filter((z) => !hideTest || !isTest(z)), [zones, hideTest])

  return (
    <>
      <h1>Dashboard</h1>
      <div className="card filters">
        <label>From<input type="date" value={from} max={to} onChange={(e) => setFrom(e.target.value)} /></label>
        <label>To<input type="date" value={to} min={from} onChange={(e) => setTo(e.target.value)} /></label>
        <label>Species
          <select value={speciesId} onChange={(e) => setSpeciesId(e.target.value)}>
            <option value="">All species</option>
            {species.map((s) => <option key={s.id} value={s.id}>{s.common_name}</option>)}
          </select>
        </label>
        <label className="check"><input type="checkbox" checked={hideTest} onChange={(e) => setHideTest(e.target.checked)} /> Hide TEST data</label>
        <span className="muted small">{loading ? 'Loading…' : 'Only logs that fishers chose to share.'}</span>
      </div>

      {error && <div className="msg error">{error}</div>}
      {refError && <div className="msg error">{refError}</div>}

      {data && !data.has_any ? (
        <div className="card muted">
          No shared logs yet. Numbers appear here after fishers turn on sharing in the app (Settings) and their phone
          goes online.
        </div>
      ) : data ? (
        <div className={loading ? 'dash loading' : 'dash'}>
          <SummaryCards s={data.summary} />

          <section className="card">
            <h2>Catches inside restricted zones</h2>
            <p className="muted small hint-top">
              Zone = the zone the phone found the fisher inside when the catch was logged (the same check that showed the warning).
            </p>
            {data.in_zones.length === 0 ? <Empty text="No catches inside restricted zones in this range." /> : (
              <div className="table-wrap short">
                <table>
                  <thead><tr><th>Date</th><th>Zone</th><th>Authority</th><th>Species</th><th className="num">Catches</th><th className="num">Fish</th></tr></thead>
                  <tbody>
                    {data.in_zones.map((r) => (
                      <tr key={`${r.zone_id}-${r.species_id}-${r.day}`} className="static">
                        <td>{r.day}</td><td>{r.zone_name}</td><td>{r.authority ?? '–'}</td><td>{r.species_name}</td>
                        <td className="num">{fmt(r.catches)}</td><td className="num">{fmt(r.fish)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>

          <section className="card">
            <h2>Catches per species</h2>
            {data.per_species.length === 0 ? <Empty /> : (
              <div className="two-charts">
                <SpeciesBars title="Fish count" rows={data.per_species} dataKey="fish" />
                <SpeciesBars title="Weight (kg)" rows={data.per_species} dataKey="kg" />
              </div>
            )}
          </section>

          <section className="card">
            <h2>Catches per day</h2>
            {data.summary.catches === 0 ? <Empty /> : <CatchesPerDay rows={data.per_day} />}
          </section>

          <section className="card map-card dash-map-card">
            <h2>Where catches are logged</h2>
            <DashboardMap zones={mapZones} cells={data.grid} />
            <p className="muted small privacy-note">
              Areas with too few catches are hidden to protect fishers' privacy (an area of about 1 km is shown only
              with at least 3 catches from at least 2 different phones).
              {data.summary.catches > 0 && data.grid.length === 0 && ' No area has enough catches yet.'}
            </p>
          </section>

          <ModelCheck weekly={data.model_weekly} perSpecies={data.model_species} />
        </div>
      ) : !error && <div className="card muted">Loading…</div>}
    </>
  )
}

function Empty({ text = 'No catches in this range.' }: { text?: string }) {
  return <div className="muted empty">{text}</div>
}

function SummaryCards({ s }: { s: Summary }) {
  const cards = [
    { label: 'Catches', value: fmt(s.catches) },
    { label: 'Fish caught', value: fmt(s.fish) },
    { label: 'Weight', value: `${fmt(s.kg)} kg`, hint: 'only catches with a weight' },
    { label: 'Identifications', value: fmt(s.identifications) },
    { label: '"Not sure"', value: pct(s.not_sure_pct), hint: 'of identifications' },
    { label: 'Phones sharing', value: fmt(s.devices), hint: 'with logs in this range' },
  ]
  return (
    <div className="stats">
      {cards.map((c) => (
        <div key={c.label} className="card stat">
          <div className="muted small">{c.label}</div>
          <div className="stat-value">{c.value}</div>
          {c.hint && <div className="muted small">{c.hint}</div>}
        </div>
      ))}
    </div>
  )
}

/** Horizontal bars, one row per species, in the order the database sorted them (most fish first). */
function SpeciesBars({ title, rows, dataKey }: { title: string; rows: SpeciesCount[]; dataKey: 'fish' | 'kg' }) {
  return (
    <div>
      <div className="chart-title">{title}</div>
      <ResponsiveContainer width="100%" height={rows.length * 28 + 30}>
        <BarChart data={rows} layout="vertical" margin={{ top: 0, right: 16, bottom: 0, left: 0 }} barCategoryGap={4}>
          <CartesianGrid horizontal={false} stroke={palette.grid} />
          <XAxis type="number" tick={axisTick} axisLine={false} tickLine={false} allowDecimals={dataKey === 'kg'} />
          <YAxis type="category" dataKey="species_name" width={130} tick={axisTick} axisLine={false} tickLine={false} interval={0} />
          <Tooltip cursor={{ fill: palette.lightBlue }} formatter={(v) => [dataKey === 'kg' ? `${v} kg` : `${v} fish`, title]} />
          <Bar dataKey={dataKey} fill={dataKey === 'kg' ? palette.ocean : palette.navy} radius={[0, 4, 4, 0]} maxBarSize={18} />
        </BarChart>
      </ResponsiveContainer>
    </div>
  )
}

function CatchesPerDay({ rows }: { rows: DayCount[] }) {
  return (
    <ResponsiveContainer width="100%" height={220}>
      <LineChart data={rows} margin={{ top: 8, right: 16, bottom: 0, left: 0 }}>
        <CartesianGrid vertical={false} stroke={palette.grid} />
        <XAxis dataKey="day" tickFormatter={shortDate} tick={axisTick} axisLine={{ stroke: palette.border }} tickLine={false} minTickGap={24} />
        <YAxis allowDecimals={false} tick={axisTick} axisLine={false} tickLine={false} width={36} />
        <Tooltip labelFormatter={(d) => shortDate(String(d))} formatter={(v) => [v, 'Catches']} />
        <Line type="linear" dataKey="catches" stroke={palette.teal} strokeWidth={2} dot={false} activeDot={{ r: 4 }} />
      </LineChart>
    </ResponsiveContainer>
  )
}

/** Is the model struggling? "Not sure" = top probability below 0.50 (FishClassifier on the phone). */
function ModelCheck({ weekly, perSpecies }: { weekly: ModelWeek[]; perSpecies: ModelSpecies[] }) {
  return (
    <section className="card">
      <h2>Model check</h2>
      <p className="muted small hint-top">
        From shared identifications. "Not sure" = the model's top guess was below 50%; such results count under that
        best guess. A high "Not sure" rate or a low average confidence for one species means the model struggles with it.
      </p>
      {weekly.length === 0 ? <Empty text="No identifications in this range." /> : (
        <div className="dash-row">
          <div>
            <div className="chart-title">"Not sure" per week (%)</div>
            <ResponsiveContainer width="100%" height={200}>
              <LineChart data={weekly} margin={{ top: 8, right: 16, bottom: 0, left: 0 }}>
                <CartesianGrid vertical={false} stroke={palette.grid} />
                <XAxis dataKey="week" tickFormatter={shortDate} tick={axisTick} axisLine={{ stroke: palette.border }} tickLine={false} />
                <YAxis domain={[0, 100]} tick={axisTick} axisLine={false} tickLine={false} width={36} />
                <Tooltip labelFormatter={(d) => `Week of ${shortDate(String(d))}`} formatter={(v) => [`${v}%`, '"Not sure"']} />
                <Line type="linear" dataKey="not_sure_pct" stroke={palette.ocean} strokeWidth={2} dot={{ r: 4 }} />
              </LineChart>
            </ResponsiveContainer>
            <table className="compact">
              <thead><tr><th>Week of</th><th className="num">Identifications</th><th className="num">Avg confidence</th><th className="num">"Not sure"</th></tr></thead>
              <tbody>
                {weekly.map((w) => (
                  <tr key={w.week} className="static">
                    <td>{shortDate(w.week)}</td><td className="num">{fmt(w.identifications)}</td>
                    <td className="num">{Math.round(w.avg_confidence * 100)}%</td><td className="num">{pct(w.not_sure_pct)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <div className="table-wrap short">
            <table>
              <thead><tr><th>Species (best guess)</th><th className="num">Identifications</th><th className="num">Avg confidence</th><th className="num">"Not sure"</th></tr></thead>
              <tbody>
                {perSpecies.map((r) => (
                  <tr key={r.species_id ?? 'none'} className="static">
                    <td>{r.species_name}</td><td className="num">{fmt(r.identifications)}</td>
                    <td className="num">{Math.round(r.avg_confidence * 100)}%</td>
                    <td className="num">{r.not_sure_pct >= 50 ? <span className="tag red">{pct(r.not_sure_pct)}</span> : pct(r.not_sure_pct)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
    </section>
  )
}
