import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AttendanceApiError } from '../api/attendanceApi'
import LeaveManagementPage from './LeaveManagementPage'
import {
  attendanceEmployees,
  attendancePage,
  sampleLeaveRequest,
  sampleLeaveType,
} from '../test/attendanceTestUtils'
import {
  click,
  deferred,
  pageText,
  renderEmployeeRoute,
  setInput,
  setSelect,
  settle,
  submitForm,
  submitFormAt,
} from '../test/employeeTestUtils'

const apiMocks = vi.hoisted(() => ({
  listEmployees: vi.fn(),
  listLeaveTypes: vi.fn(),
  listLeaveRequests: vi.fn(),
  createLeaveType: vi.fn(),
  updateLeaveType: vi.fn(),
  createLeaveRequest: vi.fn(),
  approveLeaveRequest: vi.fn(),
  rejectLeaveRequest: vi.fn(),
  cancelLeaveRequest: vi.fn(),
  getCurrentOrganization: vi.fn(),
  logoutOrganization: vi.fn(),
}))

vi.mock('../api/attendanceApi', async () => {
  const actual = await vi.importActual<typeof import('../api/attendanceApi')>(
    '../api/attendanceApi',
  )
  return {
    ...actual,
    listLeaveTypes: apiMocks.listLeaveTypes,
    listLeaveRequests: apiMocks.listLeaveRequests,
    createLeaveType: apiMocks.createLeaveType,
    updateLeaveType: apiMocks.updateLeaveType,
    createLeaveRequest: apiMocks.createLeaveRequest,
    approveLeaveRequest: apiMocks.approveLeaveRequest,
    rejectLeaveRequest: apiMocks.rejectLeaveRequest,
    cancelLeaveRequest: apiMocks.cancelLeaveRequest,
  }
})

vi.mock('../api/employeeApi', async () => {
  const actual = await vi.importActual<typeof import('../api/employeeApi')>(
    '../api/employeeApi',
  )
  return { ...actual, listEmployees: apiMocks.listEmployees }
})

vi.mock('../api/organizationApi', async () => {
  const actual = await vi.importActual<typeof import('../api/organizationApi')>(
    '../api/organizationApi',
  )
  return {
    ...actual,
    getCurrentOrganization: apiMocks.getCurrentOrganization,
    logoutOrganization: apiMocks.logoutOrganization,
  }
})

function renderPage() {
  return renderEmployeeRoute(
    <LeaveManagementPage />,
    '/organization/attendance/leave',
    '/organization/attendance/leave',
  )
}

beforeEach(() => {
  vi.clearAllMocks()
  apiMocks.getCurrentOrganization.mockResolvedValue({
    id: 7,
    name: 'Acme',
    email: 'acme@example.com',
    role: 'ORGANIZATION_ADMIN',
  })
  apiMocks.listEmployees.mockResolvedValue(attendanceEmployees())
  apiMocks.listLeaveTypes.mockResolvedValue([sampleLeaveType])
  apiMocks.listLeaveRequests.mockResolvedValue(attendancePage([sampleLeaveRequest]))
  apiMocks.createLeaveType.mockResolvedValue({ ...sampleLeaveType, id: 30 })
  apiMocks.updateLeaveType.mockResolvedValue(sampleLeaveType)
  apiMocks.createLeaveRequest.mockResolvedValue(sampleLeaveRequest)
  apiMocks.approveLeaveRequest.mockResolvedValue({
    ...sampleLeaveRequest,
    status: 'APPROVED',
  })
  apiMocks.rejectLeaveRequest.mockResolvedValue({
    ...sampleLeaveRequest,
    status: 'REJECTED',
  })
  apiMocks.cancelLeaveRequest.mockResolvedValue({
    ...sampleLeaveRequest,
    status: 'CANCELLED',
  })
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('LeaveManagementPage', () => {
  it('shows a loading state while leave requests are pending', async () => {
    const pending = deferred<ReturnType<typeof attendancePage>>()
    apiMocks.listLeaveRequests.mockReturnValueOnce(pending.promise)

    const view = renderPage()
    await settle()
    expect(pageText(view.container)).toContain('Loading leave requests...')
    view.unmount()
    pending.resolve(attendancePage([sampleLeaveRequest]))
  })

  it('renders leave types and requests', async () => {
    const view = renderPage()
    await settle()

    const text = pageText(view.container)
    expect(text).toContain('Annual')
    expect(text).toContain('Ada Lovelace')
    expect(text).toContain('Family event')
    expect(text).toContain('PENDING')

    view.unmount()
  })

  it('creates a leave type with a safe payload', async () => {
    const view = renderPage()
    await settle()

    setInput(view.container, 'leave-type-name', '  Sick Leave  ')
    submitForm(view.container)
    await settle()

    expect(apiMocks.createLeaveType).toHaveBeenCalledWith({
      name: 'Sick Leave',
      paid: true,
      active: true,
      version: null,
    })
    expect(pageText(view.container)).toContain('Leave type created successfully.')
    view.unmount()
  })

  it('creates a leave request with trimmed reason', async () => {
    const view = renderPage()
    await settle()

    setSelect(view.container, 'leave-request-employee', '11')
    setSelect(view.container, 'leave-request-type', '6')
    setInput(view.container, 'leave-request-start', '2026-07-01')
    setInput(view.container, 'leave-request-end', '2026-07-02')
    setInput(view.container, 'leave-request-reason', '  Personal work  ')
    submitFormAt(view.container, 1)
    await settle()

    expect(apiMocks.createLeaveRequest).toHaveBeenCalledWith({
      employeeId: 11,
      leaveTypeId: 6,
      startDate: '2026-07-01',
      endDate: '2026-07-02',
      reason: 'Personal work',
    })
    expect(pageText(view.container)).toContain('Leave request created successfully.')
    view.unmount()
  })

  it('requires confirmation before approving, rejecting and cancelling leave', async () => {
    const view = renderPage()
    await settle()

    const actionButtons = view.container.querySelectorAll(
      '.leave-requests-table tbody tr:first-child .employee-row-actions button',
    )
    expect(actionButtons.length).toBe(3)

    click(
      view.container,
      '.leave-requests-table tbody tr:first-child .employee-row-actions button:first-child',
    )
    expect(pageText(view.container)).toContain('approve leave request')
    expect(apiMocks.approveLeaveRequest).not.toHaveBeenCalled()
    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()
    expect(apiMocks.approveLeaveRequest).toHaveBeenCalledWith(8, 0)

    click(
      view.container,
      '.leave-requests-table tbody tr:first-child .employee-row-actions button:nth-child(2)',
    )
    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()
    expect(apiMocks.rejectLeaveRequest).toHaveBeenCalledWith(8, 0)

    click(
      view.container,
      '.leave-requests-table tbody tr:first-child .employee-row-actions button:nth-child(3)',
    )
    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()
    expect(apiMocks.cancelLeaveRequest).toHaveBeenCalledWith(8, 0)

    view.unmount()
  })

  it('surfaces a safe conflict when a leave decision is stale', async () => {
    apiMocks.approveLeaveRequest.mockRejectedValueOnce(
      new AttendanceApiError(409, 'The attendance record changed. Reload it and try again.'),
    )
    const view = renderPage()
    await settle()

    click(
      view.container,
      '.leave-requests-table tbody tr:first-child .employee-row-actions button:first-child',
    )
    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()

    expect(pageText(view.container)).toContain(
      'The attendance record changed. Reload it and try again.',
    )
    view.unmount()
  })

  it('redirects on 401 and hides backend details', async () => {
    apiMocks.listLeaveTypes.mockRejectedValueOnce(new AttendanceApiError(401, 'secret'))
    const view = renderPage()
    await settle()

    expect(pageText(view.container)).toContain('Sign in page')
    expect(pageText(view.container)).not.toContain('secret')
    view.unmount()
  })
})
