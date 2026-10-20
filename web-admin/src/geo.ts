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

/**
 * Philippine Area of Responsibility (PAGASA), [lon, lat], closed. Same polygon as par_boundary() in
 * backend/supabase/zones_par_check.sql, which also blocks zones outside it in the database.
 */
export const PAR_RING: Position[] = [[115, 5], [115, 15], [120, 21], [120, 25], [135, 25], [135, 5], [115, 5]]

export const PAR_MESSAGE =
  'This zone is outside the Philippine Area of Responsibility (PAR). Please draw it inside the dashed line.'

/** True when p lies on the segment a–b (small tolerance for rounding). */
function onSegment(p: Position, a: Position, b: Position): boolean {
  const cross = (b[0] - a[0]) * (p[1] - a[1]) - (b[1] - a[1]) * (p[0] - a[0])
  if (Math.abs(cross) > 1e-9) return false
  return p[0] >= Math.min(a[0], b[0]) - 1e-9 && p[0] <= Math.max(a[0], b[0]) + 1e-9 &&
    p[1] >= Math.min(a[1], b[1]) - 1e-9 && p[1] <= Math.max(a[1], b[1]) + 1e-9
}

/** Point in polygon (ray casting). A point on the edge counts as inside, like PostGIS st_coveredby. */
function inRing(p: Position, ring: Position[]): boolean {
  let inside = false
  for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
    const a = ring[i]
    const b = ring[j]
    if (onSegment(p, a, b)) return true
    if (a[1] > p[1] !== b[1] > p[1] && p[0] < ((b[0] - a[0]) * (p[1] - a[1])) / (b[1] - a[1]) + a[0]) inside = !inside
  }
  return inside
}

/**
 * Every vertex of the zone is inside PAR. A quick check before saving: the database check is stricter (a long edge
 * between two inside points could still cut the corner near Batanes), and its message is shown if it rejects the zone.
 */
export function insidePar(g: ZoneGeometry): boolean {
  const polygons = g.type === 'Polygon' ? [g.coordinates] : g.coordinates
  return polygons.every((rings) => rings.every((ring) => ring.every((p) => inRing(p, PAR_RING))))
}
