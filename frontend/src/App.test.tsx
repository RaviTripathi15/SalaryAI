import { act } from 'react'
import { createRoot } from 'react-dom/client'
import { renderToStaticMarkup } from 'react-dom/server'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import App from './App'

const apiMocks = vi.hoisted(() => ({
  getCurrentOrganization: vi.fn(),
  getCurrentPlatformAdmin: vi.fn(),
}))

vi.mock('./api/organizationApi', async () => {
  const actual = await vi.importActual<typeof import('./api/organizationApi')>(
    './api/organizationApi',
  )

  return {
    ...actual,
    getCurrentOrganization: apiMocks.getCurrentOrganization,
  }
})

vi.mock('./api/platformAdminApi', async () => {
  const actual = await vi.importActual<typeof import('./api/platformAdminApi')>(
    './api/platformAdminApi',
  )

  return {
    ...actual,
    getCurrentPlatformAdmin: apiMocks.getCurrentPlatformAdmin,
  }
})

function renderApp(path: string) {
  const container = document.createElement('div')
  document.body.appendChild(container)
  const root = createRoot(container)

  act(() => {
    root.render(
      <MemoryRouter initialEntries={[path]}>
        <App />
      </MemoryRouter>,
    )
  })

  return {
    container,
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

describe('sign-in page', () => {
  it('renders required organization and account fields', () => {
    const markup = renderToStaticMarkup(
      <MemoryRouter>
        <App />
      </MemoryRouter>,
    )

    expect(markup).toContain('Welcome back')
    expect(markup).toContain('id="organization"')
    expect(markup).toContain('id="email"')
    expect(markup).toContain('type="password"')
    expect(markup).toContain('Sign in')
  })
})

describe('protected route verification', () => {
  it('redirects direct organization navigation after an expired session', async () => {
    apiMocks.getCurrentOrganization.mockRejectedValue(new Error('expired'))

    const view = renderApp('/organization/dashboard')
    await settle()

    expect(pageText(view.container)).toContain('Welcome back')
    expect(pageText(view.container)).not.toContain('Checking your session...')
    expect(pageText(view.container)).not.toContain(
      'Checking your organization session...',
    )
    view.unmount()
  })

  it('redirects direct platform-admin navigation to the admin sign-in page', async () => {
    apiMocks.getCurrentPlatformAdmin.mockRejectedValue(new Error('expired'))

    const view = renderApp('/platform-admin/dashboard')
    await settle()

    expect(pageText(view.container)).toContain('Administrator sign in')
    expect(pageText(view.container)).not.toContain('Welcome back')
    view.unmount()
  })
})
