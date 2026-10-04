// IsdaYou colours for places that cannot use CSS variables (Recharts SVG props, Leaflet path styles).
// The same palette is defined once for the page styles as CSS variables in styles.css (:root). Keep both in sync.
export const palette = {
  navy: '#143D6B',
  ocean: '#1E6BA8',
  teal: '#0F9D8E',
  aqua: '#4CCBC6',
  lightBlue: '#EAF4FB',
  gray: '#6B7280',
  darkNavy: '#0B2E4A',
  border: '#D3E3F0',
  grid: '#E3EEF7',
}
// Zones are NOT in this palette on purpose: they stay orange on every map (ZoneMap, DashboardMap),
// the colour that stands out on blue water and on the blue theme.
