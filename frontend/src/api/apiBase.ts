// Build-time public API path prefix. Empty (the default) keeps every request
// same-origin and relative, which is the safest session-cookie mode. Only a
// root-relative path is accepted: a cross-origin API would also require CORS,
// SameSite=None cookies, and a CSP change, none of which Phase 7B ships.
const configuredBaseUrl = import.meta.env.VITE_API_BASE_URL?.trim() ?? ''

function normalizedBaseUrl(): string {
  if (!configuredBaseUrl) {
    return ''
  }

  const invalid =
    'VITE_API_BASE_URL must be a same-origin root path such as /gateway.'

  if (
    !configuredBaseUrl.startsWith('/') ||
    configuredBaseUrl.startsWith('//') ||
    configuredBaseUrl.includes('?') ||
    configuredBaseUrl.includes('#') ||
    configuredBaseUrl.includes('\\')
  ) {
    throw new Error(invalid)
  }

  return configuredBaseUrl.replace(/\/+$/, '')
}

const API_BASE_URL = normalizedBaseUrl()

/**
 * Resolve a same-origin API path against an optional public API path prefix.
 *
 * Keeping the default empty preserves the existing relative `/api/v1/...`
 * contract used by cookies and CSRF. A configured prefix is intended for a
 * same-origin reverse proxy such as `/gateway`.
 */
export function apiUrl(path: string): string {
  if (!path.startsWith('/api/v1/')) {
    throw new Error('API paths must start with /api/v1/.')
  }

  return `${API_BASE_URL}${path}`
}
