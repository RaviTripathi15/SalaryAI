import { act } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { AttendanceApiError } from '../api/attendanceApi'
import ScheduleManagementPage from './ScheduleManagementPage'
import {
  attendanceEmployees,
  sampleAssignment,
  sampleSchedule,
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
  listSchedules: vi.fn(),
  listAssignments: vi.fn(),
  createSchedule: vi.fn(),
  updateSchedule: vi.fn(),
  deleteSchedule: vi.fn(),
  createAssignment: vi.fn(),
  updateAssignment: vi.fn(),
  deleteAssignment: vi.fn(),
  getCurrentOrganization: vi.fn(),
  logoutOrganization: vi.fn(),
}))

vi.mock('../api/attendanceApi', async () => {
  const actual = await vi.importActual<typeof import('../api/attendanceApi')>(
    '../api/attendanceApi',
  )
  return {
    ...actual,
    listSchedules: apiMocks.listSchedules,
    listAssignments: apiMocks.listAssignments,
    createSchedule: apiMocks.createSchedule,
    updateSchedule: apiMocks.updateSchedule,
    deleteSchedule: apiMocks.deleteSchedule,
    createAssignment: apiMocks.createAssignment,
    updateAssignment: apiMocks.updateAssignment,
    deleteAssignment: apiMocks.deleteAssignment,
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
    <ScheduleManagementPage />,
    '/organization/attendance/schedules',
    '/organization/attendance/schedules',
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
  apiMocks.listSchedules.mockResolvedValue([sampleSchedule])
  apiMocks.listAssignments.mockResolvedValue([sampleAssignment])
  apiMocks.createSchedule.mockResolvedValue({ ...sampleSchedule, id: 20 })
  apiMocks.updateSchedule.mockResolvedValue(sampleSchedule)
  apiMocks.deleteSchedule.mockResolvedValue(undefined)
  apiMocks.createAssignment.mockResolvedValue(sampleAssignment)
  apiMocks.updateAssignment.mockResolvedValue(sampleAssignment)
  apiMocks.deleteAssignment.mockResolvedValue(undefined)
})

afterEach(() => {
  document.body.innerHTML = ''
  vi.restoreAllMocks()
})

describe('ScheduleManagementPage', () => {
  it('shows a loading state while schedules are pending', async () => {
    const pending = deferred<typeof sampleSchedule[]>()
    apiMocks.listSchedules.mockReturnValueOnce(pending.promise)

    const view = renderPage()
    await settle()
    expect(pageText(view.container)).toContain('Loading schedules...')
    view.unmount()
    pending.resolve([sampleSchedule])
  })

  it('renders schedules and assignments from the backend', async () => {
    const view = renderPage()
    await settle()

    const text = pageText(view.container)
    expect(text).toContain('Standard')
    expect(text).toContain('Ada Lovelace')
    expect(text).toContain('MON,TUE,WED,THU,FRI')

    view.unmount()
  })

  it('creates a schedule with normalized payload', async () => {
    const view = renderPage()
    await settle()

    setInput(view.container, 'schedule-name', '  Late Shift  ')
    setInput(view.container, 'schedule-start', '12:00')
    setInput(view.container, 'schedule-end', '21:00')
    setInput(view.container, 'schedule-break', '45')
    setInput(view.container, 'schedule-from', '2026-02-01')
    submitForm(view.container)
    await settle()

    expect(apiMocks.createSchedule).toHaveBeenCalledWith({
      name: 'Late Shift',
      startTime: '12:00',
      endTime: '21:00',
      breakMinutes: 45,
      workingDays: 'MON,TUE,WED,THU,FRI',
      effectiveFrom: '2026-02-01',
      effectiveTo: null,
      active: true,
      overnight: false,
      version: null,
    })
    expect(pageText(view.container)).toContain('Schedule created successfully.')

    view.unmount()
  })

  it('shows a safe stale-version error when updating a schedule', async () => {
    apiMocks.updateSchedule.mockRejectedValueOnce(
      new AttendanceApiError(409, 'The attendance record changed. Reload it and try again.'),
    )
    const view = renderPage()
    await settle()

    click(view.container, 'table tbody tr:first-child .employee-secondary-button')
    setInput(view.container, 'schedule-name', 'Renamed')
    submitForm(view.container)
    await settle()

    expect(apiMocks.updateSchedule).toHaveBeenCalledWith(
      4,
      expect.objectContaining({ name: 'Renamed', version: 1 }),
    )
    expect(pageText(view.container)).toContain(
      'The attendance record changed. Reload it and try again.',
    )
    view.unmount()
  })

  it('confirms before deleting a schedule', async () => {
    const view = renderPage()
    await settle()

    click(view.container, 'table tbody tr:first-child .employee-danger-button')
    expect(pageText(view.container)).toContain('Delete schedule')
    expect(apiMocks.deleteSchedule).not.toHaveBeenCalled()

    click(view.container, '[role="dialog"] .employee-danger-button')
    await settle()

    expect(apiMocks.deleteSchedule).toHaveBeenCalledWith(4, 1)
    expect(pageText(view.container)).toContain('Schedule deleted successfully.')
    view.unmount()
  })

  it('creates an assignment with the selected employee and schedule', async () => {
    const view = renderPage()
    await settle()

    setSelect(view.container, 'assignment-employee', '11')
    setSelect(view.container, 'assignment-schedule', '4')
    setInput(view.container, 'assignment-from', '2026-03-01')
    submitFormAt(view.container, 1)
    await settle()

    expect(apiMocks.createAssignment).toHaveBeenCalledWith({
      employeeId: 11,
      scheduleId: 4,
      effectiveFrom: '2026-03-01',
      effectiveTo: null,
      version: null,
    })
    expect(pageText(view.container)).toContain('Schedule assigned successfully.')
    view.unmount()
  })

  it('keeps a historical employee selectable when editing an assignment', async () => {
    apiMocks.listAssignments.mockResolvedValue([
      { ...sampleAssignment, employeeId: 99, employeeCode: 'OLD-1', employeeName: 'Old Employee' },
    ])
    const view = renderPage()
    await settle()

    const editButtons = view.container.querySelectorAll(
      '.employee-row-actions .employee-secondary-button',
    )
    expect(editButtons.length).toBeGreaterThan(1)
    act(() => {
      (editButtons[1] as HTMLButtonElement).click()
    })
    await settle()

    const select = view.container.querySelector('#assignment-employee') as HTMLSelectElement
    expect(Array.from(select.options).some((option) => option.value === '99')).toBe(true)
    expect(select.value).toBe('99')
    view.unmount()
  })

  it('redirects on 401 and hides backend details', async () => {
    apiMocks.listSchedules.mockRejectedValueOnce(new AttendanceApiError(401, 'secret'))
    const view = renderPage()
    await settle()

    expect(pageText(view.container)).toContain('Sign in page')
    expect(pageText(view.container)).not.toContain('secret')
    view.unmount()
  })
})
