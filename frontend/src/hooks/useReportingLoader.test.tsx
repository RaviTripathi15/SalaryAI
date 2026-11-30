import { act } from 'react'
import type { ReactElement } from 'react'
import { createRoot } from 'react-dom/client'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ReportingApiError } from '../api/reportingApi'
import { settle } from '../test/employeeTestUtils'
import { useReportingLoader } from './useReportingLoader'

const navigateMock = vi.hoisted(() => vi.fn())
const reverifyMock = vi.hoisted(() => vi.fn())

vi.mock('react-router-dom', async () => {
  const actual = await vi.importActual<typeof import('react-router-dom')>(
    'react-router-dom',
  )
  return { ...actual, useNavigate: () => navigateMock }
})

vi.mock('../utils/reportingSession', async () => {
  const actual = await vi.importActual<typeof import('../utils/reportingSession')>(
    '../utils/reportingSession',
  )
  return { ...actual, reverifyReportingSession: reverifyMock }
})

function Harness({
  load,
  enabled = true,
}: {
  load: (signal: AbortSignal) => Promise<string>
  enabled?: boolean
}) {
  const { data, isLoading, error } = useReportingLoader(load, enabled)
  return (
    <div>
      <span data-testid="data">{data ?? ''}</span>
      <span data-testid="state">{isLoading ? 'loading' : 'idle'}</span>
      <span data-testid="error">{error}</span>
    </div>
  )
}

function renderHarness(element: ReactElement) {
  const container = document.createElement('div')
  document.body.appendChild(container)
  const root = createRoot(container)
  act(() => {
    root.render(element)
  })
  return {
    container,
    rerender(next: ReactElement) {
      act(() => {
        root.render(next)
      })
    },
    unmount() {
      act(() => root.unmount())
      container.remove()
    },
  }
}

function textOf(container: HTMLElement, testId: string): string {
  return container.querySelector(`[data-testid="${testId}"]`)?.textContent ?? ''
}

beforeEach(() => {
  vi.clearAllMocks()
  reverifyMock.mockReset()
})

afterEach(() => {
  document.body.innerHTML = ''
})

describe('useReportingLoader', () => {
  it('keeps a safe session-expired message when 403 re-verification fails', async () => {
    reverifyMock.mockImplementation(
      async (_error: unknown, onInvalid: () => void) => {
        onInvalid()
        return true
      },
    )
    const load = vi.fn().mockRejectedValue(new ReportingApiError(403, 'secret'))
    const view = renderHarness(<Harness load={load} />)
    await settle()

    expect(textOf(view.container, 'error')).toBe(
      'Your organization session is not active. Please sign in again.',
    )
    expect(textOf(view.container, 'state')).toBe('idle')
    expect(textOf(view.container, 'data')).toBe('')
    expect(navigateMock).toHaveBeenCalledWith('/', { replace: true })
    view.unmount()
  })

  it('keeps the forbidden message when re-verification still authorizes the user', async () => {
    reverifyMock.mockResolvedValue(false)
    const load = vi.fn().mockRejectedValue(new ReportingApiError(403, 'secret'))
    const view = renderHarness(<Harness load={load} />)
    await settle()

    expect(textOf(view.container, 'error')).toBe(
      'This account is not authorized for the organization workspace.',
    )
    expect(textOf(view.container, 'state')).toBe('idle')
    expect(navigateMock).not.toHaveBeenCalled()
    view.unmount()
  })

  it('does not request or stay loading while validation blocks the loader', async () => {
    const load = vi.fn().mockResolvedValue('loaded')
    const view = renderHarness(<Harness load={load} enabled={false} />)
    await settle()

    expect(load).not.toHaveBeenCalled()
    expect(textOf(view.container, 'state')).toBe('idle')
    expect(textOf(view.container, 'error')).toBe('')

    view.rerender(<Harness load={load} enabled />)
    await settle()
    expect(load).toHaveBeenCalledTimes(1)
    expect(textOf(view.container, 'data')).toBe('loaded')
    expect(textOf(view.container, 'state')).toBe('idle')
    view.unmount()
  })
})
