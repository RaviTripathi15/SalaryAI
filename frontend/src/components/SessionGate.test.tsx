import { act } from 'react'
import { createRoot } from 'react-dom/client'
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import SessionGate from './SessionGate'

const apiMocks = vi.hoisted(() => ({
  getCurrentOrganization: vi.fn(),
  getCurrentPlatformAdmin: vi.fn(),
}))

vi.mock('../api/organizationApi', () => ({
  getCurrentOrganization: apiMocks.getCurrentOrganization,
}))

vi.mock('../api/platformAdminApi', () => ({
  getCurrentPlatformAdmin: apiMocks.getCurrentPlatformAdmin,
}))

function LocationProbe() {
  const location = useLocation()
  return <span data-testid="location">{location.pathname}</span>
}

function renderGate(
  kind: 'organization' | 'platform-admin',
  protectedPath: string,
) {
  const container = document.createElement('div')
  document.body.appendChild(container)
  const root = createRoot(container)

  act(() => {
    root.render(
      <MemoryRouter initialEntries={[protectedPath]}>
        <LocationProbe />
        <Routes>
          <Route
            path={protectedPath}
            element={
              <SessionGate kind={kind}>
                <p>PROTECTED_CONTENT</p>
              </SessionGate>
            }
          />
          <Route path="/" element={<p>ORG_SIGN_IN</p>} />
          <Route path="/platform-admin/login" element={<p>ADMIN_SIGN_IN</p>} />
        </Routes>
      </MemoryRouter>,
    )
  })

  return {
    container,
    path: () =>
      container.querySelector('[data-testid="location"]')?.textContent ?? '',
    unmount: () => {
      act(() => root.unmount())
    },
  }
}

async function settle() {
  await act(async () => {
    await Promise.resolve()
    await Promise.resolve()
  })
}

function pageText(container: HTMLElement): string {
  return container.textContent ?? ''
}

beforeEach(() => {
  apiMocks.getCurrentOrganization.mockReset()
  apiMocks.getCurrentPlatformAdmin.mockReset()
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.clearAllMocks()
})

describe('SessionGate', () => {
  it('waits for session verification before rendering a protected page', async () => {
    let resolveSession!: (identity: unknown) => void
    const pending = new Promise((resolve) => {
      resolveSession = resolve
    })
    apiMocks.getCurrentOrganization.mockReturnValue(pending)

    const view = renderGate('organization', '/organization/employees')

    expect(pageText(view.container)).toContain('Checking your session...')
    expect(pageText(view.container)).not.toContain('PROTECTED_CONTENT')

    await act(async () => {
      resolveSession({
        id: 7,
        name: 'Acme',
        email: 'admin@example.com',
        role: 'ORGANIZATION_ADMIN',
      })
      await pending
    })

    expect(pageText(view.container)).toContain('PROTECTED_CONTENT')
    expect(view.path()).toBe('/organization/employees')
    view.unmount()
  })

  it('redirects an expired organization session to the sign-in page', async () => {
    apiMocks.getCurrentOrganization.mockRejectedValue(new Error('expired'))

    const view = renderGate('organization', '/organization/dashboard')
    await settle()

    expect(pageText(view.container)).toContain('ORG_SIGN_IN')
    expect(pageText(view.container)).not.toContain('PROTECTED_CONTENT')
    expect(view.path()).toBe('/')
    view.unmount()
  })

  it('redirects a wrong organization principal without rendering the page', async () => {
    apiMocks.getCurrentOrganization.mockResolvedValue({
      id: 7,
      name: 'Acme',
      email: 'admin@example.com',
      role: 'ORGANIZATION_USER',
    })

    const view = renderGate('organization', '/organization/reports')
    await settle()

    expect(pageText(view.container)).toContain('ORG_SIGN_IN')
    expect(view.path()).toBe('/')
    view.unmount()
  })

  it('keeps platform-admin routes separate from organization sign-in', async () => {
    apiMocks.getCurrentPlatformAdmin.mockRejectedValue(new Error('expired'))

    const view = renderGate('platform-admin', '/platform-admin/dashboard')
    await settle()

    expect(pageText(view.container)).toContain('ADMIN_SIGN_IN')
    expect(pageText(view.container)).not.toContain('ORG_SIGN_IN')
    expect(view.path()).toBe('/platform-admin/login')
    view.unmount()
  })

  it('renders the platform-admin page for a verified administrator', async () => {
    apiMocks.getCurrentPlatformAdmin.mockResolvedValue({
      id: 1,
      email: 'admin@example.com',
      role: 'PLATFORM_ADMIN',
    })

    const view = renderGate('platform-admin', '/platform-admin/dashboard')
    await settle()

    expect(pageText(view.container)).toContain('PROTECTED_CONTENT')
    expect(view.path()).toBe('/platform-admin/dashboard')
    view.unmount()
  })
})
