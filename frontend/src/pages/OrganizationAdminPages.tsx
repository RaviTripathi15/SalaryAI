import { useCallback, useEffect, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import EmployeeWorkspaceLayout from '../components/EmployeeWorkspaceLayout'
import { AttendanceField, AttendancePanel, AttendanceState } from '../components/AttendanceUi'
import {
  OrganizationProfileApiError,
  STALE_PROFILE_VERSION_MESSAGE,
  getOrganizationProfile,
  getOrganizationSettings,
  updateOrganizationProfile,
} from '../api/organizationProfileApi'
import type { OrganizationProfile, OrganizationSettings } from '../api/organizationProfileApi'
import { organizationProfileMutationMessage } from '../utils/organizationProfileSession'
import { hasStatus, isAbortError } from '../utils/attendanceUi'

const LOAD_PROFILE_FAILURE = 'Unable to load organization profile. Please try again.'
const LOAD_SETTINGS_FAILURE = 'Unable to load organization settings. Please try again.'
const SAVE_PROFILE_FAILURE = 'Unable to save the organization profile. Please try again.'

interface ProfileForm {
  name: string
  email: string
  phone: string
  version: number
  status: string
}

function toForm(profile: OrganizationProfile): ProfileForm {
  return {
    name: profile.name,
    email: profile.email,
    phone: profile.phone,
    version: profile.version,
    status: profile.status,
  }
}

function validate(form: ProfileForm): string {
  if (!form.name.trim()) return 'Organization name is required.'
  if (!form.email.trim()) return 'Organization email is required.'
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email.trim())) return 'Enter a valid organization email address.'
  if (!form.phone.trim()) return 'Organization phone is required.'
  if (!Number.isInteger(form.version) || form.version < 0) return 'Version is required.'
  return ''
}

export function OrganizationProfilePage() {
  const navigate = useNavigate()
  const [form, setForm] = useState<ProfileForm | null>(null)
  const [isLoading, setIsLoading] = useState(true)
  const [loadError, setLoadError] = useState('')
  const [saveError, setSaveError] = useState('')
  const [success, setSuccess] = useState('')
  const [isSaving, setIsSaving] = useState(false)
  const saveRef = useRef(false)
  const mountedRef = useRef(true)

  const load = useCallback(async () => {
    try {
      const profile = await getOrganizationProfile()
      if (!mountedRef.current) return
      setForm(toForm(profile))
    } catch (error) {
      if (!mountedRef.current || isAbortError(error)) return
      if (hasStatus(error, 401)) { navigate('/', { replace: true }); return }
      if (hasStatus(error, 403)) {
        const message = await organizationProfileMutationMessage(error, LOAD_PROFILE_FAILURE, () => navigate('/', { replace: true }))
        if (mountedRef.current && message !== null) setLoadError(message)
        return
      }
      setLoadError(error instanceof Error && error.message ? error.message : LOAD_PROFILE_FAILURE)
    } finally {
      if (mountedRef.current) setIsLoading(false)
    }
  }, [navigate])

  useEffect(() => {
    mountedRef.current = true
    const timer = window.setTimeout(() => { void load() }, 0)
    return () => { mountedRef.current = false; window.clearTimeout(timer) }
  }, [load])

  async function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!form || saveRef.current) return
    const validation = validate(form)
    if (validation) { setSaveError(validation); return }

    saveRef.current = true
    setIsSaving(true)
    setSaveError('')
    setSuccess('')
    try {
      const updated = await updateOrganizationProfile({
        name: form.name.trim(),
        email: form.email.trim(),
        phone: form.phone.trim(),
        version: form.version,
      })
      if (!mountedRef.current) return
      setForm(toForm(updated))
      setSuccess('Organization profile saved successfully.')
    } catch (error) {
      if (!mountedRef.current || isAbortError(error)) return
      if (
        hasStatus(error, 409) &&
        error instanceof OrganizationProfileApiError &&
        error.message === STALE_PROFILE_VERSION_MESSAGE
      ) {
        // Only a stale version should be silently reloaded; other 409 responses
        // (for example duplicate email) must show their safe server message.
        await load()
        if (mountedRef.current) {
          setSaveError('Organization profile changed. Reloaded the latest version. Review and save again.')
        }
        return
      }
      const message = await organizationProfileMutationMessage(error, SAVE_PROFILE_FAILURE, () => navigate('/', { replace: true }))
      if (mountedRef.current && message !== null) setSaveError(message)
    } finally {
      saveRef.current = false
      if (mountedRef.current) setIsSaving(false)
    }
  }

  return (
    <EmployeeWorkspaceLayout
      title="Organization profile"
      subtitle="Manage your organization contact details. Status is read-only."
      eyebrow="ORGANIZATION ADMINISTRATION"
      success={success}
    >
      <AttendancePanel title="Profile details">
        <AttendanceState isLoading={isLoading} error={loadError} loadingLabel="Loading organization profile...">
          {form && (
            <form className="attendance-form-grid" onSubmit={(e) => void handleSubmit(e)} noValidate>
              <AttendanceField id="org-profile-name" label="Organization name">
                <input id="org-profile-name" value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} maxLength={150} required />
              </AttendanceField>
              <AttendanceField id="org-profile-email" label="Email">
                <input id="org-profile-email" type="email" value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} maxLength={255} required />
              </AttendanceField>
              <AttendanceField id="org-profile-phone" label="Phone">
                <input id="org-profile-phone" value={form.phone} onChange={(e) => setForm({ ...form, phone: e.target.value })} maxLength={40} required />
              </AttendanceField>
              <AttendanceField id="org-profile-status" label="Status">
                <input id="org-profile-status" value={form.status} readOnly disabled />
              </AttendanceField>
              <input type="hidden" name="version" value={form.version} readOnly />
              {saveError && <p className="employee-error attendance-form-message" role="alert">{saveError}</p>}
              <div className="attendance-form-actions">
                <button type="submit" className="employee-primary-button" disabled={isSaving}>
                  {isSaving ? 'Saving...' : 'Save profile'}
                </button>
              </div>
            </form>
          )}
        </AttendanceState>
      </AttendancePanel>
    </EmployeeWorkspaceLayout>
  )
}

export function OrganizationSettingsPage() {
  const navigate = useNavigate()
  const [settings, setSettings] = useState<OrganizationSettings | null>(null)
  const [isLoading, setIsLoading] = useState(true)
  const [error, setError] = useState('')

  useEffect(() => {
    let active = true
    getOrganizationSettings()
      .then((data) => { if (active) { setSettings(data); setError('') } })
      .catch(async (loadError) => {
        if (!active || isAbortError(loadError)) return
        if (hasStatus(loadError, 401)) { navigate('/', { replace: true }); return }
        const message = await organizationProfileMutationMessage(loadError, LOAD_SETTINGS_FAILURE, () => navigate('/', { replace: true }))
        if (active && message !== null) setError(message)
      })
      .finally(() => { if (active) setIsLoading(false) })
    return () => { active = false }
  }, [navigate])

  return (
    <EmployeeWorkspaceLayout
      title="Organization settings"
      subtitle="Read-only organization and payroll/attendance configuration summary."
      eyebrow="ORGANIZATION ADMINISTRATION"
    >
      <AttendancePanel title="Configuration summary" description="Attendance and payroll configuration is managed in their existing pages and is not overwritten here.">
        <AttendanceState isLoading={isLoading} error={error} loadingLabel="Loading organization settings...">
          {settings && (
            <div className="attendance-detail-grid">
              <div className="attendance-detail-row"><dt>Organization name</dt><dd>{settings.profile.name}</dd></div>
              <div className="attendance-detail-row"><dt>Organization status</dt><dd>{settings.organizationStatus}</dd></div>
              <div className="attendance-detail-row"><dt>Attendance time zone</dt><dd>{settings.attendanceTimeZoneId ?? 'Not configured'}</dd></div>
              <div className="attendance-detail-row"><dt>Attendance calculation policy</dt><dd>{settings.attendanceCalculationPolicy ?? 'Not configured'}</dd></div>
              <div className="attendance-detail-row"><dt>Payroll lock through</dt><dd>{settings.payrollLockThrough ?? 'Not locked'}</dd></div>
            </div>
          )}
        </AttendanceState>
        <div className="attendance-form-actions" style={{ marginTop: 16 }}>
          <Link className="employee-secondary-button" to="/organization/profile">Edit profile</Link>
          <Link className="employee-secondary-button" to="/organization/attendance">Attendance settings</Link>
          <Link className="employee-secondary-button" to="/organization/payroll/configurations">Payroll configuration</Link>
        </div>
      </AttendancePanel>
    </EmployeeWorkspaceLayout>
  )
}
