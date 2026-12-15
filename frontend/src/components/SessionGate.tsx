import { useEffect, useState } from 'react'
import type { ReactNode } from 'react'
import { Navigate } from 'react-router-dom'
import { getCurrentOrganization } from '../api/organizationApi'
import { getCurrentPlatformAdmin } from '../api/platformAdminApi'

type SessionKind = 'organization' | 'platform-admin'

interface SessionGateProps {
  kind: SessionKind
  children: ReactNode
}

type SessionState = 'checking' | 'ready' | 'denied'

const EXPECTED_ROLES: Record<SessionKind, string> = {
  organization: 'ORGANIZATION_ADMIN',
  'platform-admin': 'PLATFORM_ADMIN',
}

const SIGN_IN_ROUTES: Record<SessionKind, string> = {
  organization: '/',
  'platform-admin': '/platform-admin/login',
}

function hasExpectedRole(identity: unknown, expectedRole: string): boolean {
  return (
    typeof identity === 'object' &&
    identity !== null &&
    'role' in identity &&
    (identity as { role?: unknown }).role === expectedRole
  )
}

// Defense in depth only. Backend authorization remains the authoritative
// security boundary; this gate prevents a protected page from rendering before
// its session has been checked and handles expired sessions consistently.
function SessionGate({ kind, children }: SessionGateProps) {
  const [state, setState] = useState<SessionState>('checking')

  useEffect(() => {
    let active = true

    async function verifySession() {
      try {
        const identity =
          kind === 'organization'
            ? await getCurrentOrganization()
            : await getCurrentPlatformAdmin()

        if (active) {
          setState(
            hasExpectedRole(identity, EXPECTED_ROLES[kind])
              ? 'ready'
              : 'denied',
          )
        }
      } catch {
        if (active) {
          setState('denied')
        }
      }
    }

    void verifySession()

    return () => {
      active = false
    }
  }, [kind])

  if (state === 'checking') {
    return (
      <main className="admin-dashboard-page">
        <p role="status">Checking your session...</p>
      </main>
    )
  }

  if (state === 'denied') {
    return <Navigate to={SIGN_IN_ROUTES[kind]} replace />
  }

  return <>{children}</>
}

export default SessionGate
