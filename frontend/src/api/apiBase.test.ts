import { afterEach, describe, expect, it, vi } from 'vitest'

async function loadApiUrl() {
  vi.resetModules()
  return (await import('./apiBase')).apiUrl
}

afterEach(() => {
  vi.unstubAllEnvs()
  vi.resetModules()
})

describe('apiUrl', () => {
  it('keeps the existing relative path by default', async () => {
    const apiUrl = await loadApiUrl()

    expect(apiUrl('/api/v1/csrf')).toBe('/api/v1/csrf')
    expect(apiUrl('/api/v1/organizations/me')).toBe(
      '/api/v1/organizations/me',
    )
  })

  it('prefixes a root-relative API base without duplicate slashes', async () => {
    vi.stubEnv('VITE_API_BASE_URL', '/gateway/')
    expect((await loadApiUrl())('/api/v1/csrf')).toBe(
      '/gateway/api/v1/csrf',
    )

    vi.stubEnv('VITE_API_BASE_URL', '/')
    expect((await loadApiUrl())('/api/v1/csrf')).toBe('/api/v1/csrf')
  })

  it('rejects unsafe or cross-origin API bases', async () => {
    for (const value of [
      '//api.example.com',
      'https://api.example.com',
      'http://api.example.com',
      'ftp://api.example.com',
      'not a url',
      'https://user:pass@api.example.com',
      'https://api.example.com/prefix',
      'https://api.example.com/?token=abc',
      'https://api.example.com/#section',
      '/gateway?token=abc',
      '/gateway#section',
      '/gateway\\api',
    ]) {
      vi.resetModules()
      vi.stubEnv('VITE_API_BASE_URL', value)
      await expect(import('./apiBase')).rejects.toThrow(
        'VITE_API_BASE_URL must be a same-origin root path such as /gateway.',
      )
    }
  })

  it('rejects paths outside the versioned API namespace', async () => {
    const apiUrl = await loadApiUrl()

    expect(() => apiUrl('/actuator/health')).toThrow(
      'API paths must start with /api/v1/.',
    )
  })
})
