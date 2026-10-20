import '../leaflet-setup'
import '@geoman-io/leaflet-geoman-free'
import { useEffect, useRef } from 'react'
import L from 'leaflet'
import { GeoJSON, MapContainer, Marker, Polyline, TileLayer, Tooltip, useMap } from 'react-leaflet'
import { PAR_RING, type ZoneGeometry } from '../geo'

export type MapZone = { id: string; name: string; is_active: boolean; updated_at: string; geometry: ZoneGeometry }

/** view = show the shape being edited, edit = drag its points, draw = click a new polygon on the map. */
export type ShapeMode = 'view' | 'edit' | 'draw'

type Props = {
  zones: MapZone[]
  selectedId: string | null
  /** Shape of the selected / new zone as it is in the form (may differ from the saved one). */
  shape: ZoneGeometry | null
  shapeMode: ShapeMode
  /** Changes whenever the editor must start again from `shape` (other zone, undo, redraw). */
  shapeKey: number
  onShapeChange: (g: ZoneGeometry) => void
  onSelect: (id: string) => void
  /** Zoom to these shapes whenever `n` changes. */
  focus: { shapes: ZoneGeometry[]; n: number } | null
}

// Laguna de Bay, used before any zone is loaded.
const LAGUNA_DE_BAY: L.LatLngExpression = [14.38, 121.24]

const activeStyle: L.PathOptions = { color: '#c2410c', weight: 2, fillColor: '#f97316', fillOpacity: 0.25 }
const inactiveStyle: L.PathOptions = { color: '#64748b', weight: 2, dashArray: '6 6', fillColor: '#94a3b8', fillOpacity: 0.1 }
const editStyle: L.PathOptions = { color: '#1E6BA8', weight: 3, fillColor: '#4CCBC6', fillOpacity: 0.35 } // IsdaYou ocean blue + aqua

// PAR limit: thin dashed gray line with a small label, only for orientation (cannot be clicked or edited).
const parLine: L.LatLngTuple[] = PAR_RING.map(([lon, lat]) => [lat, lon])
const parStyle: L.PathOptions = { color: '#6b7280', weight: 1.5, dashArray: '6 6', fill: false, interactive: false }
const parLabel = L.divIcon({ className: 'par-label', html: 'PAR limit', iconSize: [64, 18], iconAnchor: [0, 0] })

export default function ZoneMap(props: Props) {
  const { zones, selectedId, onSelect, shapeMode } = props
  // While drawing or moving points, clicks must go to the editor, not select another zone.
  const clickable = shapeMode === 'view'
  return (
    <MapContainer center={LAGUNA_DE_BAY} zoom={10} className="zone-map">
      <TileLayer
        attribution='&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
        url="https://tile.openstreetmap.org/{z}/{x}/{y}.png"
        maxZoom={19}
      />
      {zones
        .filter((z) => z.id !== selectedId) // the selected zone is drawn by ShapeEditor from the form's shape
        .map((z) => (
          // GeoJSON layers do not update their data, so the key makes React re-create them after a save.
          <GeoJSON
            key={`${z.id}-${z.updated_at}-${z.is_active}-${clickable}`}
            data={z.geometry}
            style={z.is_active ? activeStyle : inactiveStyle}
            interactive={clickable}
            eventHandlers={{ click: () => onSelect(z.id) }}
            pmIgnore
          >
            {clickable && <Tooltip sticky>{z.name}{z.is_active ? '' : ' (inactive)'}</Tooltip>}
          </GeoJSON>
        ))}
      <Polyline positions={parLine} pathOptions={parStyle} pmIgnore snapIgnore />
      <Marker position={[24.8, 125.5]} icon={parLabel} interactive={false} keyboard={false} pmIgnore snapIgnore />
      <ShapeEditor {...props} />
      <AutoResize />
      <FitTo focus={props.focus} />
      <div className="map-legend leaflet-bottom leaflet-left">
        <div className="leaflet-control">
          <span className="swatch active" /> active <span className="swatch inactive" /> inactive <span className="swatch editing" /> selected <span className="swatch par" /> PAR limit
        </div>
      </div>
    </MapContainer>
  )
}

/** Shows the selected/new zone's shape and lets the admin draw it or move its points (leaflet-geoman). */
function ShapeEditor({ shape, shapeMode, shapeKey, onShapeChange }: Props) {
  const map = useMap()
  // Refs so the effect below always sees the latest values without restarting on every point move.
  const shapeRef = useRef(shape)
  shapeRef.current = shape
  const onChangeRef = useRef(onShapeChange)
  onChangeRef.current = onShapeChange

  useEffect(() => {
    if (shapeMode === 'draw') {
      // allowSelfIntersection: false = geoman refuses a point that would make the edges cross.
      map.pm.enableDraw('Polygon', { allowSelfIntersection: false, pathOptions: editStyle, templineStyle: editStyle, hintlineStyle: { ...editStyle, dashArray: '4 4' } })
      const created = (e: { layer: L.Layer }) => {
        const layer = e.layer as L.Polygon
        const g = layer.toGeoJSON().geometry as ZoneGeometry
        map.removeLayer(layer) // the parent switches to 'edit', which draws the shape again below
        onChangeRef.current(g)
      }
      map.on('pm:create', created)
      return () => {
        map.off('pm:create', created)
        map.pm.disableDraw()
      }
    }

    const g = shapeRef.current
    if (!g) return
    const layer = L.geoJSON(g, { style: editStyle }).getLayers()[0] as L.Polygon
    layer.addTo(map)
    if (shapeMode === 'edit') {
      layer.pm.enable({ allowSelfIntersection: false })
      // pm:edit fires after a point is dragged, added (click a middle marker) or removed (right-click a point).
      layer.on('pm:edit', () => onChangeRef.current(layer.toGeoJSON().geometry as ZoneGeometry))
    }
    return () => {
      if (layer.pm.enabled()) layer.pm.disable()
      map.removeLayer(layer)
    }
  }, [map, shapeMode, shapeKey])

  return null
}

/** Leaflet measures its box once; tell it when the page layout changes the box size (else grey tiles). */
export function AutoResize() {
  const map = useMap()
  useEffect(() => {
    const observer = new ResizeObserver(() => map.invalidateSize())
    observer.observe(map.getContainer())
    return () => observer.disconnect()
  }, [map])
  return null
}

function FitTo({ focus }: { focus: Props['focus'] }) {
  const map = useMap()
  useEffect(() => {
    if (!focus || focus.shapes.length === 0) return
    const bounds = L.geoJSON(focus.shapes).getBounds()
    if (bounds.isValid()) map.fitBounds(bounds, { padding: [30, 30], maxZoom: 16 })
  }, [map, focus])
  return null
}
