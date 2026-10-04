// leaflet-geoman (drawing/editing polygons) attaches itself to the global `L`, so Leaflet must be global
// before geoman is imported. Import this file first, then '@geoman-io/leaflet-geoman-free'.
import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import '@geoman-io/leaflet-geoman-free/dist/leaflet-geoman.css'

;(window as unknown as { L: typeof L }).L = L
