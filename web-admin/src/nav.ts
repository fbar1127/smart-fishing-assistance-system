// The portal has three addresses: / (login or the admin pages), /forgot-password and /reset-password.
// No router library: App listens for 'popstate' (browser back/forward and navigate() below) and re-reads the path.
export function navigate(to: string, replace = false) {
  if (replace) window.history.replaceState(null, '', to)
  else window.history.pushState(null, '', to)
  window.dispatchEvent(new PopStateEvent('popstate'))
}
