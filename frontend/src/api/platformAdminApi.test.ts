import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  getPendingOrganizations,
  loginPlatformAdmin,
  reviewOrganization,
} from './platformAdminApi'

const fetchMock = vi.fn()

function jsonResponse(payload: unknown, status = 200): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => payload,
    text: async () => JSON.stringify(payload),
  } as Response
}

function csrfResponse(): Response {
  return jsonResponse({ headerName: 'X-XSRF-TOKEN', token: 'test-token' })
}

async function expectMessage(
  operation: Promise<unknown>,
  expectedMessage: string,
) {
  let captured: unknown

  try {
    await operation
  } catch (error) {
    captured = error
  }

  expect(captured).toBeInstanceOf(Error)
  expect((captured as Error).message).toBe(expectedMessage)
}

beforeEach(() => {
  fetchMock.mockReset()
  vi.stubGlobal('fetch', fetchMock)
})

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('platformAdminApi error handling', () => {
  it('hides raw 401 details behind the invalid-credentials message', async () => {
    fetchMock
      .mockResolvedValueOnce(csrfResponse())
      .mockResolvedValueOnce(jsonResponse({ error: 'jdbc:secret=db-host' }, 401))

    await expectMessage(
      loginPlatformAdmin('admin@example.com', 'wrong-password'),
      'Invalid email or password.',
    )

    const loginRequest = fetchMock.mock.calls[1]
    expect(loginRequest?.[1]).toMatchObject({
      method: 'POST',
      credentials: 'include',
      headers: { 'X-XSRF-TOKEN': 'test-token' },
    })
  })

  it('preserves the explicit throttling message from the API', async () => {
    fetchMock
      .mockResolvedValueOnce(csrfResponse())
      .mockResolvedValueOnce(
        jsonResponse(
          { error: 'Too many sign-in attempts. Try again later.' },
          429,
        ),
      )

    await expectMessage(
      loginPlatformAdmin('admin@example.com', 'password'),
      'Too many sign-in attempts. Try again later.',
    )
  })

  it('does not surface raw framework errors on read endpoints', async () => {
    fetchMock.mockResolvedValueOnce(
      jsonResponse(
        {
          error:
            'org.springframework.web.servlet.NoHandlerFoundException db-host=secret',
        },
        500,
      ),
    )

    await expectMessage(
      getPendingOrganizations(),
      'Unable to complete the request. Please try again.',
    )
  })

  it('maps read-endpoint session failures to a safe session message', async () => {
    fetchMock.mockResolvedValueOnce(
      jsonResponse({ error: 'internal backend detail' }, 401),
    )

    await expectMessage(
      getPendingOrganizations(),
      'Your administrator session is not active. Please sign in again.',
    )
  })

  it('maps limiter failures during review to a safe availability message', async () => {
    fetchMock
      .mockResolvedValueOnce(csrfResponse())
      .mockResolvedValueOnce(
        jsonResponse({ error: 'internal limiter stack trace' }, 503),
      )

    await expectMessage(
      reviewOrganization(7, 'approve'),
      'Sign-in is temporarily unavailable. Please try again later.',
    )
  })
})
