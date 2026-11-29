import { useCallback, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import EmployeeWorkspaceLayout from '../components/EmployeeWorkspaceLayout'
import {
  AttendanceConfirmDialog,
  AttendanceField,
  AttendancePanel,
  AttendancePagination,
  AttendanceState,
} from '../components/AttendanceUi'
import { useAttendanceLoader } from '../hooks/useAttendanceLoader'
import * as attendanceApi from '../api/attendanceApi'
import type { HolidayResponse } from '../api/attendanceApi'
import { attendanceMutationMessage } from '../utils/attendanceSession'
import { formatDate } from '../utils/attendanceUi'

const SAVE_FAILURE_MESSAGE = 'Unable to save the attendance record. Please try again.'
const DELETE_FAILURE_MESSAGE = 'Unable to delete the attendance record. Please try again.'

interface HolidayFormProps {
  item: HolidayResponse | null
  onSaved: (message: string) => void
  onInvalid: () => void
}

function HolidayForm({ item, onSaved, onInvalid }: HolidayFormProps) {
  const [name, setName] = useState(item?.name ?? '')
  const [holidayDate, setHolidayDate] = useState(item?.holidayDate ?? '')
  const [description, setDescription] = useState(item?.description ?? '')
  const [calendarName, setCalendarName] = useState(item?.calendarName ?? '')
  const [error, setError] = useState('')
  const [isSaving, setIsSaving] = useState(false)
  const submitRef = useRef(false)

  async function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (submitRef.current) return

    if (name.trim().length === 0) {
      setError('Name is required.')
      return
    }
    if (!/^\d{4}-\d{2}-\d{2}$/.test(holidayDate)) {
      setError('Holiday date is required.')
      return
    }

    submitRef.current = true
    setIsSaving(true)
    setError('')

    const payload: attendanceApi.HolidayRequest = {
      name: name.trim(),
      holidayDate,
      description: description.trim() || null,
      calendarName: calendarName.trim() || null,
      version: item?.version ?? null,
    }

    try {
      if (item) {
        await attendanceApi.updateHoliday(item.id, payload)
        onSaved('Holiday updated successfully.')
      } else {
        await attendanceApi.createHoliday(payload)
        onSaved('Holiday created successfully.')
      }
      setName('')
      setHolidayDate('')
      setDescription('')
      setCalendarName('')
    } catch (saveError) {
      const message = await attendanceMutationMessage(saveError, SAVE_FAILURE_MESSAGE, onInvalid)
      if (message !== null) setError(message)
    } finally {
      submitRef.current = false
      setIsSaving(false)
    }
  }

  return (
    <form className="attendance-form-grid" onSubmit={(event) => void handleSubmit(event)} noValidate>
      <AttendanceField id="holiday-name" label="Holiday name">
        <input
          id="holiday-name"
          name="name"
          value={name}
          maxLength={150}
          onChange={(event) => setName(event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="holiday-date" label="Holiday date">
        <input
          id="holiday-date"
          name="holidayDate"
          type="date"
          value={holidayDate}
          onChange={(event) => setHolidayDate(event.target.value)}
          required
        />
      </AttendanceField>

      <AttendanceField id="holiday-calendar" label="Calendar name">
        <input
          id="holiday-calendar"
          name="calendarName"
          value={calendarName}
          maxLength={100}
          onChange={(event) => setCalendarName(event.target.value)}
        />
      </AttendanceField>

      <AttendanceField id="holiday-description" label="Description">
        <textarea
          id="holiday-description"
          name="description"
          value={description}
          maxLength={500}
          rows={3}
          onChange={(event) => setDescription(event.target.value)}
        />
      </AttendanceField>

      {error && (
        <p className="employee-error attendance-form-message" role="alert">
          {error}
        </p>
      )}

      <div className="attendance-form-actions">
        <button type="submit" className="employee-primary-button" disabled={isSaving}>
          {isSaving ? 'Saving...' : item ? 'Update holiday' : 'Create holiday'}
        </button>
      </div>
    </form>
  )
}

export default function HolidayManagementPage() {
  const navigate = useNavigate()
  const [editingHoliday, setEditingHoliday] = useState<HolidayResponse | null>(null)
  const [fromDate, setFromDate] = useState('')
  const [toDate, setToDate] = useState('')
  const [page, setPage] = useState(0)
  const [size, setSize] = useState(20)
  const [pendingDelete, setPendingDelete] = useState<HolidayResponse | null>(null)
  const [pageError, setPageError] = useState('')
  const [success, setSuccess] = useState('')
  const [isDeleting, setIsDeleting] = useState(false)
  const deleteRef = useRef(false)

  const loadHolidays = useCallback(
    (signal: AbortSignal) =>
      attendanceApi.listHolidays(
        { page, size, fromDate: fromDate || null, toDate: toDate || null },
        signal,
      ),
    [fromDate, page, size, toDate],
  )

  const holidays = useAttendanceLoader(loadHolidays)

  function handleSaved(message: string) {
    setSuccess(message)
    setPageError('')
    setEditingHoliday(null)
    void holidays.reload()
  }

  async function confirmDelete() {
    if (!pendingDelete || deleteRef.current) return

    deleteRef.current = true
    setIsDeleting(true)
    setPageError('')

    try {
      await attendanceApi.deleteHoliday(pendingDelete.id, pendingDelete.version)
      setSuccess('Holiday deleted successfully.')
      setPendingDelete(null)
      await holidays.reload()
    } catch (deleteError) {
      const message = await attendanceMutationMessage(
        deleteError,
        DELETE_FAILURE_MESSAGE,
        () => navigate('/', { replace: true }),
      )
      if (message !== null) setPageError(message)
    } finally {
      deleteRef.current = false
      setIsDeleting(false)
    }
  }

  return (
    <EmployeeWorkspaceLayout
      title="Holiday management"
      subtitle="Maintain the organization holiday calendar used by attendance calculations."
      eyebrow="ATTENDANCE MANAGEMENT"
      success={success}
    >
      {pageError && (
        <p className="employee-error" role="alert">
          {pageError}
        </p>
      )}

      <AttendancePanel
        title={editingHoliday ? 'Edit holiday' : 'Add holiday'}
        description="Past holidays are retained in history and cannot be deleted."
      >
        <HolidayForm
          key={editingHoliday ? `holiday-${editingHoliday.id}-${editingHoliday.version}` : 'holiday-new'}
          item={editingHoliday}
          onSaved={handleSaved}
          onInvalid={() => navigate('/', { replace: true })}
        />
        {editingHoliday && (
          <button
            type="button"
            className="employee-secondary-button"
            onClick={() => setEditingHoliday(null)}
          >
            Cancel holiday edit
          </button>
        )}
      </AttendancePanel>

      <AttendancePanel title="Holiday calendar">
        <div className="attendance-filter-grid attendance-filter-grid-compact">
          <AttendanceField id="holiday-filter-from" label="From date">
            <input
              id="holiday-filter-from"
              name="fromDate"
              type="date"
              value={fromDate}
              onChange={(event) => {
                setFromDate(event.target.value)
                setPage(0)
              }}
            />
          </AttendanceField>
          <AttendanceField id="holiday-filter-to" label="To date">
            <input
              id="holiday-filter-to"
              name="toDate"
              type="date"
              value={toDate}
              onChange={(event) => {
                setToDate(event.target.value)
                setPage(0)
              }}
            />
          </AttendanceField>
          <AttendanceField id="holiday-page-size" label="Rows per page">
            <select
              id="holiday-page-size"
              name="size"
              value={size}
              onChange={(event) => {
                setSize(Number(event.target.value))
                setPage(0)
              }}
            >
              <option value={10}>10</option>
              <option value={20}>20</option>
              <option value={50}>50</option>
            </select>
          </AttendanceField>
        </div>

        <AttendanceState
          isLoading={holidays.isLoading}
          error={holidays.error}
          empty={(holidays.data?.content.length ?? 0) === 0}
          loadingLabel="Loading holidays..."
          emptyLabel="No holidays match these filters."
        >
          {holidays.data && (
            <>
              <div className="employee-table-wrap">
                <table className="employee-table attendance-table">
                  <thead>
                    <tr>
                      <th scope="col">Holiday</th>
                      <th scope="col">Date</th>
                      <th scope="col">Calendar</th>
                      <th scope="col">Description</th>
                      <th scope="col">Version</th>
                      <th scope="col">Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {holidays.data.content.map((holiday) => (
                      <tr key={holiday.id}>
                        <td data-label="Holiday">
                          <strong>{holiday.name}</strong>
                        </td>
                        <td data-label="Date">{formatDate(holiday.holidayDate)}</td>
                        <td data-label="Calendar">{holiday.calendarName ?? '—'}</td>
                        <td data-label="Description">{holiday.description ?? '—'}</td>
                        <td data-label="Version">{holiday.version}</td>
                        <td data-label="Actions">
                          <div className="employee-row-actions">
                            <button
                              type="button"
                              className="employee-secondary-button"
                              onClick={() => setEditingHoliday(holiday)}
                            >
                              Edit
                            </button>
                            <button
                              type="button"
                              className="employee-danger-button"
                              onClick={() => setPendingDelete(holiday)}
                              disabled={isDeleting}
                            >
                              Delete
                            </button>
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <AttendancePagination
                page={holidays.data.page}
                size={holidays.data.size}
                totalElements={holidays.data.totalElements}
                totalPages={holidays.data.totalPages}
                label="holidays"
                onPageChange={setPage}
              />
            </>
          )}
        </AttendanceState>
      </AttendancePanel>

      {pendingDelete && (
        <AttendanceConfirmDialog
          title="Delete holiday"
          message={`Delete "${pendingDelete.name}" on ${pendingDelete.holidayDate}? This action cannot be undone.`}
          confirmLabel="Delete holiday"
          busy={isDeleting}
          onCancel={() => setPendingDelete(null)}
          onConfirm={() => void confirmDelete()}
        />
      )}
    </EmployeeWorkspaceLayout>
  )
}
