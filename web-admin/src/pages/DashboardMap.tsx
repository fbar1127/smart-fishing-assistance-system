import '../leaflet-setup'
import { useEffect } from 'react'
import L from 'leaflet'
import { GeoJSON, MapContainer, Rectangle, TileLayer, Tooltip, useMap } from 'react-leaflet'
import type { ZoneGeometry } from '../geo'
import { AutoResize } from './ZoneMap'

export type MapZone = { id: string; name: string; is_active: boolean; geometry: ZoneGeometry }
/** One ~1 km grid cell from admin_dashboard() (backend/supabase/dashboard.sql). Never single catches. */
export type GridCell = { south: number; west: number; north: number; east: number; catches: number; fish: number }

const LAGUNA_DE_BAY: L.LatLngExpression = [14.38, 121.24]

// Same zone colours as the Zones page.
const activeStyle: L.PathOptions = { color: '#c2410c', weight: 2, fillColor: '#f97316', fillOpacity: 0.2 }
const inactiveStyle: L.PathOptions = { color: '#64748b', weight: 2, dashArray: '6 6', fillColor: '#94a3b8', fillOpacity: 0.1 }

// Catches per cell: one IsdaYou blue, light (few) to navy (many). Cells start at 3 (the privacy minimum).
export const cellSteps = [
  { min: 20, color: '#143D6B', label: '20+' },
  { min: 10, color: '#1E6BA8', label: '10–19' },
  { min: 5, color: '#4F93CC', label: '5–9' },
  { min: 0, color: '#9CC6E8', label: '3–4' },
]
const cellColor = (n: number) => cellSteps.find((s) => n >= s.min)!.color

export default function DashboardMap({ zones, cells }: { zones: MapZone[]; cells: GridCell[] }) {
  return (
    <MapContainer center={LAGUNA_DE_BAY} zoom={10} className="dash-map">
      <TileLayer
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
        url="https://tile.openstreetmap.org/{z}/{x}/{y}.png"
        maxZoom={19}
      />
      {zones.map((z) => (
        <GeoJSON key={`${z.id}-${z.is_active}`} data={z.geometry} style={z.is_active ? activeStyle : inactiveStyle} pmIgnore>
          <Tooltip sticky>{z.name}{z.is_active ? '' : ' (inactive)'}</Tooltip>
        </GeoJSON>
      ))}
      {cells.map((c) => (
        <Rectangle
          key={`${c.south},${c.west}`}
          bounds={[[c.south, c.west], [c.north, c.east]]}
          pathOptions={{ color: '#fff', weight: 1, fillColor: cellColor(c.catches), fillOpacity: 0.7 }}
        >
          <Tooltip sticky>{c.catches} catches · {c.fish} fish</Tooltip>
        </Rectangle>
      ))}
      <AutoResize />
      <FitTo zones={zones} cells={cells} />
      <div className="map-legend leaflet-bottom leaflet-left">
        <div className="leaflet-control">
          Catches per area:
          {cellSteps.slice().reverse().map((s) => (
            <span key={s.label}><span className="swatch" style={{ borderColor: s.color, background: s.color }} />{s.label}</span>
          ))}
          <span className="swatch active" /> zone
        </div>
      </div>
    </MapContainer>
  )
}

/** Zoom to the cells, or to the active zones when there are no cells. Runs again when the data changes. */
function FitTo({ zones, cells }: { zones: MapZone[]; cells: GridCell[] }) {
  const map = useMap()
  useEffect(() => {
    let bounds: L.LatLngBounds | null = null
    if (cells.length) bounds = L.latLngBounds(cells.flatMap((c) => [[c.south, c.west], [c.north, c.east]] as L.LatLngTuple[]))
    else {
      const shown = zones.filter((z) => z.is_active).length ? zones.filter((z) => z.is_active) : zones
      if (shown.length) bounds = L.geoJSON(shown.map((z) => z.geometry)).getBounds()
    }
    if (bounds?.isValid()) map.fitBounds(bounds, { padding: [30, 30], maxZoom: 14 })
  }, [map, zones, cells])
  return null
}
