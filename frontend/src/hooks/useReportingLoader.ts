import { useCallback, useEffect, useRef, useState } from 'react'
import type { Dispatch, SetStateAction } from 'react'
import { useNavigate } from 'react-router-dom'
import { ReportingApiError, isSafeReportingMessage } from '../api/reportingApi'
import { hasStatus, isAbortError } from '../utils/attendanceUi'
import {
  forbiddenMessage,
  isSessionExpired,
  reverifyReportingSession,
} from '../utils/reportingSession'

const LOAD_FAILURE_MESSAGE =
  'Unable to load reporting information. Please try again.'
const SESSION_EXPIRED_MESSAGE =
  'Your organization session is not active. Please sign in again.'

interface ReportingLoader<T> {
  data: T | null
  isLoading: boolean
  error: string
  reload: () => Promise<void>
  setData: Dispatch<SetStateAction<T | null>>
}

export function useReportingLoader<T>(
  load: (signal: AbortSignal) => Promise<T>,
  enabled = true,
): ReportingLoader<T> {
  const navigate = useNavigate()
  const [data, setData] = useState<T | null>(null)
  const [isLoading, setIsLoading] = useState(true)
  const [error, setError] = useState('')
  const controllerRef = useRef<AbortController | null>(null)
  const mountedRef = useRef(true)

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
      controllerRef.current?.abort()
    }
  }, [])

  const reload = useCallback(async () => {
    controllerRef.current?.abort()
    const controller = new AbortController()
    controllerRef.current = controller

    if (!enabled) {
      if (mountedRef.current) {
        setData(null)
        setError('')
        setIsLoading(false)
      }
      return
    }

    setIsLoading(true)

    try {
      const result = await load(controller.signal)
      if (!mountedRef.current || controller.signal.aborted) return
      setData(result)
      setError('')
    } catch (loadError) {
      if (isAbortError(loadError) || !mountedRef.current || controller.signal.aborted) {
        return
      }
      if (isSessionExpired(loadError)) {
        if (mountedRef.current) setError(SESSION_EXPIRED_MESSAGE)
        navigate('/', { replace: true })
        return
      }
      setData(null)
      if (hasStatus(loadError, 403)) {
        let invalid = false
        try {
          invalid = await reverifyReportingSession(loadError, () => {
            if (mountedRef.current) navigate('/', { replace: true })
          })
        } catch {
          invalid = false
        }
        if (!mountedRef.current) return
        setError(invalid ? SESSION_EXPIRED_MESSAGE : forbiddenMessage())
        return
      }
      if (
        loadError instanceof ReportingApiError &&
        isSafeReportingMessage(loadError.message)
      ) {
        setError(loadError.message)
      } else {
        setError(LOAD_FAILURE_MESSAGE)
      }
    } finally {
      if (mountedRef.current && !controller.signal.aborted) {
        setIsLoading(false)
      }
    }
  }, [load, navigate, enabled])

  useEffect(() => {
    const timer = window.setTimeout(() => {
      void reload()
    }, 0)
    return () => window.clearTimeout(timer)
  }, [reload])

  return { data, isLoading, error, reload, setData }
}
