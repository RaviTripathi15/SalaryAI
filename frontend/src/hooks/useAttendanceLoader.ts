import { useCallback, useEffect, useRef, useState } from 'react'
import type { Dispatch, SetStateAction } from 'react'
import { useNavigate } from 'react-router-dom'
import {
  AttendanceApiError,
  isSafeAttendanceMessage,
} from '../api/attendanceApi'
import { hasStatus, isAbortError } from '../utils/attendanceUi'
import {
  forbiddenMessage,
  isSessionExpired,
  reverifyAttendanceSession,
} from '../utils/attendanceSession'

const LOAD_FAILURE_MESSAGE =
  'Unable to load attendance information. Please try again.'

interface AttendanceLoader<T> {
  data: T | null
  isLoading: boolean
  error: string
  reload: () => Promise<void>
  setData: Dispatch<SetStateAction<T | null>>
}

export function useAttendanceLoader<T>(
  load: (signal: AbortSignal) => Promise<T>,
): AttendanceLoader<T> {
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

    try {
      const result = await load(controller.signal)
      if (!mountedRef.current || controller.signal.aborted) return

      setData(result)
      setError('')
    } catch (loadError) {
      if (
        isAbortError(loadError) ||
        !mountedRef.current ||
        controller.signal.aborted
      ) {
        return
      }

      if (isSessionExpired(loadError)) {
        navigate('/', { replace: true })
        return
      }

      setData(null)
      if (hasStatus(loadError, 403)) {
        const invalid = await reverifyAttendanceSession(loadError, () => {
          if (mountedRef.current) navigate('/', { replace: true })
        })
        if (!mountedRef.current) return
        setError(invalid ? '' : forbiddenMessage())
        return
      }

      if (
        loadError instanceof AttendanceApiError &&
        isSafeAttendanceMessage(loadError.message)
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
  }, [load, navigate])

  useEffect(() => {
    const timer = window.setTimeout(() => {
      void reload()
    }, 0)
    return () => window.clearTimeout(timer)
  }, [reload])

  return { data, isLoading, error, reload, setData }
}
