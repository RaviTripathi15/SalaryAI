import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { OrganizationProfileApiError } from '../api/organizationProfileApi'
import { OrganizationProfilePage, OrganizationSettingsPage } from './OrganizationAdminPages'
import { pageText, renderEmployeeRoute, setInput, settle, submitForm } from '../test/employeeTestUtils'

const apiMocks = vi.hoisted(() => ({
  getOrganizationProfile: vi.fn(),
  updateOrganizationProfile: vi.fn(),
  getOrganizationSettings: vi.fn(),
  getCurrentOrganization: vi.fn(),
  logoutOrganization: vi.fn(),
}))

vi.mock('../api/organizationProfileApi', async () => {
  const actual = await vi.importActual<typeof import('../api/organizationProfileApi')>('../api/organizationProfileApi')
  return {
    ...actual,
    getOrganizationProfile: apiMocks.getOrganizationProfile,
    updateOrganizationProfile: apiMocks.updateOrganizationProfile,
    getOrganizationSettings: apiMocks.getOrganizationSettings,
  }
})

vi.mock('../api/organizationApi', async () => {
  const actual = await vi.importActual<typeof import('../api/organizationApi')>('../api/organizationApi')
  return {
    ...actual,
    getCurrentOrganization: apiMocks.getCurrentOrganization,
    logoutOrganization: apiMocks.logoutOrganization,
  }
})

function renderPage(element: React.ReactElement, path: string) {
  return renderEmployeeRoute(element, path, path)
}

beforeEach(() => {
  vi.clearAllMocks()
  apiMocks.getCurrentOrganization.mockResolvedValue({ id: 7, name: 'Acme', email: 'admin@example.com', role: 'ORGANIZATION_ADMIN' })
  apiMocks.logoutOrganization.mockResolvedValue(undefined)
  apiMocks.getOrganizationProfile.mockResolvedValue({ name: 'Acme', email: 'admin@example.com', phone: '12345', status: 'APPROVED', version: 1 })
  apiMocks.updateOrganizationProfile.mockResolvedValue({ name: 'Acme Updated', email: 'admin@example.com', phone: '12345', status: 'APPROVED', version: 2 })
  apiMocks.getOrganizationSettings.mockResolvedValue({
    attendanceTimeZoneId: 'UTC',
    attendanceCalculationPolicy: 'STANDARD',
    payrollLockThrough: '2026-01-31',
    organizationStatus: 'APPROVED',
    profile: { name: 'Acme', email: 'admin@example.com', phone: '12345', status: 'APPROVED', version: 1 },
  })
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('OrganizationProfilePage', () => {
  it('loads, validates and updates profile', async () => {
    const view = renderPage(<OrganizationProfilePage />, '/organization/profile')
    await settle()
    expect(pageText(view.container)).toContain('Organization profile')

    setInput(view.container, 'org-profile-name', '')
    submitForm(view.container)
    await settle()
    expect(pageText(view.container)).toContain('Organization name is required.')
    expect(apiMocks.updateOrganizationProfile).not.toHaveBeenCalled()

    setInput(view.container, 'org-profile-name', 'Acme Updated')
    submitForm(view.container)
    await settle()
    expect(apiMocks.updateOrganizationProfile).toHaveBeenCalledWith({ name: 'Acme Updated', email: 'admin@example.com', phone: '12345', version: 1 })
    expect(pageText(view.container)).toContain('saved successfully')
    view.unmount()
  })

  it('shows duplicate-email conflicts without reloading as a stale version', async () => {
    apiMocks.updateOrganizationProfile.mockRejectedValueOnce(
      new OrganizationProfileApiError(409, 'Organization profile conflicts with an existing record.'),
    )
    const view = renderPage(<OrganizationProfilePage />, '/organization/profile')
    await settle()
    expect(apiMocks.getOrganizationProfile).toHaveBeenCalledTimes(1)

    setInput(view.container, 'org-profile-name', 'Acme Updated')
    submitForm(view.container)
    await settle()

    expect(pageText(view.container)).toContain('Organization profile conflicts with an existing record.')
    expect(pageText(view.container)).not.toContain('Reloaded the latest version')
    expect(apiMocks.getOrganizationProfile).toHaveBeenCalledTimes(1)
    view.unmount()
  })

  it('redirects on 401 and shows safe CSRF/conflict errors with stale reload', async () => {
    apiMocks.updateOrganizationProfile.mockRejectedValueOnce(new OrganizationProfileApiError(null, 'Unable to initialize a secure request. Please try again.'))
    const view = renderPage(<OrganizationProfilePage />, '/organization/profile')
    await settle()
    setInput(view.container, 'org-profile-name', 'Acme Updated')
    submitForm(view.container)
    await settle()
    expect(pageText(view.container)).toContain('Unable to initialize a secure request. Please try again.')

    apiMocks.updateOrganizationProfile.mockRejectedValueOnce(new OrganizationProfileApiError(409, 'Organization profile changed. Reload it and try again.'))
    apiMocks.getOrganizationProfile.mockResolvedValueOnce({ name: 'Acme Reloaded', email: 'admin@example.com', phone: '12345', status: 'APPROVED', version: 5 })
    setInput(view.container, 'org-profile-name', 'Acme Updated Again')
    submitForm(view.container)
    await settle()
    expect(pageText(view.container)).toContain('Reloaded the latest version')
    view.unmount()

    apiMocks.getOrganizationProfile.mockRejectedValueOnce(new OrganizationProfileApiError(401, 'secret'))
    const view2 = renderPage(<OrganizationProfilePage />, '/organization/profile')
    await settle()
    expect(pageText(view2.container)).toContain('Sign in page')
    view2.unmount()
  })
})

describe('OrganizationSettingsPage', () => {
  it('renders read-only settings summary', async () => {
    const view = renderPage(<OrganizationSettingsPage />, '/organization/settings')
    await settle()
    const text = pageText(view.container)
    expect(text).toContain('Read-only organization and payroll/attendance configuration summary')
    expect(text).toContain('UTC')
    expect(text).toContain('STANDARD')
    expect(text).toContain('Edit profile')
    expect(text).toContain('not overwritten here')
    view.unmount()
  })
})
