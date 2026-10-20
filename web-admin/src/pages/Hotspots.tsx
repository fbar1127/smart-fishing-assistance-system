import '../leaflet-setup'
import { useEffect, useMemo, useState } from 'react'
import L from 'leaflet'
import { MapContainer, Rectangle, TileLayer, Tooltip as MapTooltip, useMap } from 'react-leaflet'
import { Bar, BarChart, CartesianGrid, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { explainError, supabase } from '../supabase'
import { palette } from '../theme'
import type { Position, ZoneGeometry } from '../geo'
import { AutoResize } from './ZoneMap'

// What catch_hotspots() returns (backend/supabase/catch_hotspots.sql): the CENTER of a ~1 km cell and counts.
// Never a device id or an exact location.
type Cell = { species_id: number | null; cell_lat: number; cell_lon: number; catches: number; fish: number; devices: number }
type SpeciesOption = { id: number; common_name: string }
type ZoneRow = { id: string; name: string; is_active: boolean; geometry: ZoneGeometry }
type Range = 'week' | 'month' | 'all'

const CEBU: L.LatLngExpression = [10.32, 123.9]
const HALF = 0.005 // half a cell: the rectangle is center ± 0.005°

// Areas with catches from fewer different phones than this are hidden (privacy). Set VITE_HOTSPOT_MIN_DEVICES in
// .env.local (or the Vercel environment); a missing or invalid value means 3. Use 1 only for testing with one phone.
const MIN_DEVICES = (() => {
  const n = Number.parseInt(String(import.meta.env.VITE_HOTSPOT_MIN_DEVICES ?? ''), 10)
  return Number.isInteger(n) && n >= 1 ? n : 3
})()

// Fish per cell: one IsdaYou blue, light (few) to navy (many).
const fishSteps = [
  { min: 50, color: '#143D6B', label: '50+' },
  { min: 20, color: '#1E6BA8', label: '20–49' },
  { min: 5, color: '#4F93CC', label: '5–19' },
  { min: 0, color: '#9CC6E8', label: '1–4' },
]
const fishColor = (n: number) => fishSteps.find((s) => n >= s.min)!.color
const fmt = (n: number) => Number(n).toLocaleString()
const axisTick = { fontSize: 12, fill: palette.gray }

/** Start of the range in the admin's time zone: Monday 00:00 this week, the 1st of this month, or no limit. */
function rangeStart(r: Range): string | null {
  const d = new Date()
  d.setHours(0, 0, 0, 0)
  if (r === 'week') d.setDate(d.getDate() - ((d.getDay() + 6) % 7))
  else if (r === 'month') d.setDate(1)
  else return null
  return d.toISOString()
}

/** Ray casting on one ring ([lon, lat] pairs). */
function inRing(ring: Position[], lon: number, lat: number): boolean {
  let inside = false
  for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
    const [xi, yi] = ring[i]
    const [xj, yj] = ring[j]
    if (yi > lat !== yj > lat && lon < ((xj - xi) * (lat - yi)) / (yj - yi) + xi) inside = !inside
  }
  return inside
}

/** Inside the outer ring and not in a hole, for a Polygon or MultiPolygon. */
function inZone(g: ZoneGeometry, lon: number, lat: number): boolean {
  const polygons = g.type === 'Polygon' ? [g.coordinates] : g.coordinates
  return polygons.some((rings) => inRing(rings[0], lon, lat) && !rings.slice(1).some((h) => inRing(h, lon, lat)))
}

export default function Hotspots() {
  const [speciesId, setSpeciesId] = useState('')
  const [range, setRange] = useState<Range>('month')
  const [species, setSpecies] = useState<SpeciesOption[]>([])
  const [zones, setZones] = useState<ZoneRow[]>([])
  const [cells, setCells] = useState<Cell[] | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [refError, setRefError] = useState('')

  // Species for the filter and active zones for naming areas: loaded once.
  useEffect(() => {
    supabase.from('species').select('id,common_name').order('common_name').then(({ data, error }) => {
      if (error) return setRefError(explainError(error))
      setSpecies(data as SpeciesOption[])
    })
    supabase.from('admin_zones').select('id,name,is_active,geometry').eq('is_active', true).then(({ data, error }) => {
      if (error) return setRefError(explainError(error))
      setZones(data as ZoneRow[])
    })
  }, [])

  // Grouping happens in the database; the page only asks again when a filter changes.
  useEffect(() => {
    let current = true
    setLoading(true)
    supabase
      .rpc('catch_hotspots', {
        p_species_id: speciesId === '' ? null : Number(speciesId),
        p_from: rangeStart(range),
        p_to: null,
        p_min_devices: MIN_DEVICES,
      })
      .then(({ data, error }) => {
        if (!current) return
        setLoading(false)
        if (error) return setError(explainError(error))
        setError('')
        setCells(data as Cell[])
      })
    return () => { current = false }
  }, [speciesId, range])

  const speciesLabel = speciesId === '' ? 'All' : species.find((s) => String(s.id) === speciesId)?.common_name ?? 'Species'

  // Top 10 cells by fish, named after the active zone the cell center lies in, else "Area near <lat>, <lon>".
  const top = useMemo(() => (cells ?? [])
    .slice()
    .sort((a, b) => b.fish - a.fish || b.catches - a.catches)
    .slice(0, 10)
    .map((c) => {
      const zone = zones.find((z) => inZone(z.geometry, c.cell_lon, c.cell_lat))
      return { ...c, area: zone ? zone.name : `Area near ${c.cell_lat.toFixed(2)}, ${c.cell_lon.toFixed(2)}` }
    }), [cells, zones])

  return (
    <>
      <h1>Catch hotspots</h1>
      <div className="card filters">
        <label>Species
          <select value={speciesId} onChange={(e) => setSpeciesId(e.target.value)}>
            <option value="">All species</option>
            {species.map((s) => <option key={s.id} value={s.id}>{s.common_name}</option>)}
          </select>
        </label>
        <label>Period
          <select value={range} onChange={(e) => setRange(e.target.value as Range)}>
            <option value="week">This week</option>
            <option value="month">This month</option>
            <option value="all">All time</option>
          </select>
        </label>
        <span className="muted small">{loading ? 'Loading…' : 'Only logs that fishers chose to share.'}</span>
      </div>

      {error && <div className="msg error">{error}</div>}
      {refError && <div className="msg error">{refError}</div>}

      <div className={loading ? 'dash loading' : 'dash'}>
        <section className="card map-card dash-map-card">
          <h2>Where {speciesId === '' ? 'fish are' : speciesLabel + ' is'} caught</h2>
          <MapContainer center={CEBU} zoom={10} className="dash-map">
            <TileLayer
              attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
              url="https://tile.openstreetmap.org/{z}/{x}/{y}.png"
              maxZoom={19}
            />
            {(cells ?? []).map((c) => (
              <Rectangle
                key={`${c.cell_lat},${c.cell_lon}`}
                bounds={[[c.cell_lat - HALF, c.cell_lon - HALF], [c.cell_lat + HALF, c.cell_lon + HALF]]}
                pathOptions={{ color: '#fff', weight: 1, fillColor: fishColor(c.fish), fillOpacity: 0.75 }}
              >
                <MapTooltip sticky>{speciesLabel}: {fmt(c.fish)} fish in {fmt(c.catches)} catches</MapTooltip>
              </Rectangle>
            ))}
            <AutoResize />
            <FitCells cells={cells ?? []} />
            <div className="map-legend leaflet-bottom leaflet-left">
              <div className="leaflet-control">
                Fish per area:
                {fishSteps.slice().reverse().map((s) => (
                  <span key={s.label}><span className="swatch" style={{ borderColor: s.color, background: s.color }} />{s.label}</span>
                ))}
              </div>
            </div>
          </MapContainer>
          <p className="muted small privacy-note">
            Locations are grouped into about 1 km areas. Exact spots and fisher IDs are never shown.
            {MIN_DEVICES > 1
              ? ` Areas with fewer than ${MIN_DEVICES} phones are hidden.`
              : ' Every area is shown, even with only 1 phone (testing setting).'}
          </p>
        </section>

        <section className="card">
          <h2>Top areas</h2>
          {cells && cells.length === 0 ? (
            <div className="muted empty">
              No shared catches with a location for this species and period yet. Areas appear here after fishers turn
              on sharing in the app and their phone goes online.
            </div>
          ) : (
            <ResponsiveContainer width="100%" height={top.length * 32 + 30}>
              <BarChart data={top} layout="vertical" margin={{ top: 0, right: 16, bottom: 0, left: 0 }} barCategoryGap={4}>
                <CartesianGrid horizontal={false} stroke={palette.grid} />
                <XAxis type="number" tick={axisTick} axisLine={false} tickLine={false} allowDecimals={false} />
                <YAxis type="category" dataKey="area" width={200} tick={axisTick} axisLine={false} tickLine={false} interval={0} />
                <Tooltip cursor={{ fill: palette.lightBlue }}
                  formatter={(v, _n, item) => [`${fmt(Number(v))} fish in ${fmt((item.payload as Cell).catches)} catches`, speciesLabel]} />
                <Bar dataKey="fish" fill={palette.navy} radius={[0, 4, 4, 0]} maxBarSize={20} />
              </BarChart>
            </ResponsiveContainer>
          )}
        </section>
      </div>
    </>
  )
}

/** Zoom to the cells when there are any; otherwise the map stays centered on Cebu. */
function FitCells({ cells }: { cells: Cell[] }) {
  const map = useMap()
  useEffect(() => {
    if (!cells.length) return
    const bounds = L.latLngBounds(cells.flatMap((c) => [
      [c.cell_lat - HALF, c.cell_lon - HALF], [c.cell_lat + HALF, c.cell_lon + HALF],
    ] as L.LatLngTuple[]))
    if (bounds.isValid()) map.fitBounds(bounds, { padding: [30, 30], maxZoom: 13 })
  }, [map, cells])
  return null
}
