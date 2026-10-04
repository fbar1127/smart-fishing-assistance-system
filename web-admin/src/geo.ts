// Small GeoJSON helpers for the Zones page. GeoJSON order is [longitude, latitude].

export type Position = number[]
export type ZoneGeometry =
  | { type: 'Polygon'; coordinates: Position[][] }
  | { type: 'MultiPolygon'; coordinates: Position[][][] }

const EARTH_RADIUS_M = 6378137

/** Area of one ring in m² on a sphere (same method as turf's area / Leaflet.draw's geodesicArea). */
function ringArea(ring: Position[]): number {
  let total = 0
  const n = ring.length
  if (n < 3) return 0
  const rad = (d: number) => (d * Math.PI) / 180
  for (let i = 0; i < n; i++) {
    const p1 = ring[i]
    const p2 = ring[(i + 1) % n]
    const p3 = ring[(i + 2) % n]
    total += (rad(p3[0]) - rad(p1[0])) * Math.sin(rad(p2[1]))
  }
  return Math.abs((total * EARTH_RADIUS_M * EARTH_RADIUS_M) / 2)
}

/** Polygon area: outer ring minus holes. */
function polygonArea(rings: Position[][]): number {
  return rings.reduce((sum, ring, i) => sum + (i === 0 ? ringArea(ring) : -ringArea(ring)), 0)
}

/** Area of a zone boundary in km². */
export function areaKm2(g: ZoneGeometry): number {
  const polygons = g.type === 'Polygon' ? [g.coordinates] : g.coordinates
  return polygons.reduce((sum, p) => sum + polygonArea(p), 0) / 1_000_000
}

/** Above this the form warns: Laguna de Bay itself is about 900 km², a single zone is usually far smaller. */
export const LARGE_ZONE_KM2 = 500
