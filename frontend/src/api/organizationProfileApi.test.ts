import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from './organizationProfileApi'
import { OrganizationProfileApiError } from './organizationProfileApi'

const csrfMocks = vi.hoisted(() => ({
  getCsrfToken: vi.fn(),
}))

vi.mock('./organizationApi', async () => {
  const actual = await vi.importActual<typeof import('./organizationApi')>('./organizationApi')
  return { ...actual, getCsrfToken: csrfMocks.getCsrfToken }
})

const fetchMock = vi.fn()
function jsonResponse(payload: unknown, status = 200): Response {
  return { ok: status >= 200 && status < 300, status, json: async () => payload } as Response
}

async function expectApiError(op: Promise<unknown>, status: number | null, message: string) {
  let err: unknown
  try { await op } catch (e) { err = e }
  expect(err).toBeInstanceOf(OrganizationProfileApiError)
  expect((err as OrganizationProfileApiError).status).toBe(status)
  expect((err as OrganizationProfileApiError).message).toBe(message)
}

beforeEach(() => {
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
  csrfMocks.getCsrfToken.mockResolvedValue({ headerName: 'X-XSRF-TOKEN', token: 'csrf-token' })
})

afterEach(() => {
  vi.unstubAllGlobals()
  vi.clearAllMocks()
})

describe('organizationProfileApi', () => {
  it('loads profile and settings with credentials', async () => {
    const profile = { name: 'Acme', email: 'a@b.com', phone: '123', status: 'APPROVED', version: 2 }
    const settings = { attendanceTimeZoneId: 'UTC', attendanceCalculationPolicy: 'STANDARD', payrollLockThrough: '2026-01-31', organizationStatus: 'APPROVED', profile }
    fetchMock.mockResolvedValueOnce(jsonResponse(profile)).mockResolvedValueOnce(jsonResponse(settings))

    await expect(api.getOrganizationProfile()).resolves.toEqual(profile)
    await expect(api.getOrganizationSettings()).resolves.toEqual(settings)

    expect(fetchMock.mock.calls[0][0]).toBe('/api/v1/organizations/profile')
    expect(fetchMock.mock.calls[0][1]).toEqual(expect.objectContaining({ method: 'GET', credentials: 'include' }))
    expect(fetchMock.mock.calls[1][0]).toBe('/api/v1/organizations/settings')
  })

  it('updates profile with CSRF and JSON body', async () => {
    const profile = { name: 'Acme', email: 'a@b.com', phone: '123', status: 'APPROVED', version: 3 }
    fetchMock.mockResolvedValueOnce(jsonResponse(profile))

    await api.updateOrganizationProfile({ name: 'Acme', email: 'a@b.com', phone: '123', version: 2 })

    expect(csrfMocks.getCsrfToken).toHaveBeenCalledTimes(1)
    expect(fetchMock.mock.calls[0][1]).toEqual(expect.objectContaining({
      method: 'PUT',
      credentials: 'include',
      headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': 'csrf-token' },
      body: JSON.stringify({ name: 'Acme', email: 'a@b.com', phone: '123', version: 2 }),
    }))
  })

  it('maps safe errors and hides unknown details', async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse({ error: 'secret' }, 401))
      .mockResolvedValueOnce(jsonResponse({ error: 'Organization profile changed. Reload it and try again.' }, 409))
      .mockResolvedValueOnce(jsonResponse({ error: 'db host=secret' }, 409))

    await expectApiError(api.getOrganizationProfile(), 401, 'Your organization session is not active. Please sign in again.')
    await expectApiError(api.getOrganizationProfile(), 409, 'Organization profile changed. Reload it and try again.')
    await expectApiError(api.getOrganizationProfile(), 409, 'Unable to load organization information. Please try again.')
  })

  it('maps CSRF failure to safe message', async () => {
    csrfMocks.getCsrfToken.mockRejectedValueOnce(new Error('bad'))
    await expectApiError(api.updateOrganizationProfile({ name: 'A', email: 'a@b.com', phone: '1', version: 1 }), null, 'Unable to initialize a secure request. Please try again.')
  })
})
