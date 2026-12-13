import { createContext, useContext, useEffect, useMemo, useState } from 'react'
import { api } from './api'
const Context = createContext(null)
export const useSession = () => useContext(Context)
function restore() {
  try {
    const s = JSON.parse(sessionStorage.getItem('eventcraft'))
    if (
      s?.until > Date.now() &&
      s.accessToken &&
      ['USER', 'ADMIN'].includes(s.user?.role)
    )
      return s
  } catch {
    /* Unavailable or malformed browser storage. */
  }
  return null
}
export function Session({ children }) {
  const [session, set] = useState(restore)
  const [expired, notice] = useState(false)
  const client = useMemo(
    () =>
      api(session, () => {
        if (restore()?.accessToken === session?.accessToken || !restore()) {
          notice(true)
          set(null)
        }
      }),
    [session],
  )
  useEffect(() => {
    try {
      if (!session) sessionStorage.removeItem('eventcraft')
      else sessionStorage.setItem('eventcraft', JSON.stringify(session))
    } catch {
      /* Continue with memory only. */
    }
    if (!session) return
    const timer = setTimeout(
      () => {
        notice(true)
        set(null)
      },
      Math.max(0, session.until - Date.now()),
    )
    return () => clearTimeout(timer)
  }, [session])
  function signIn({ accessToken, user, expiresIn }) {
    notice(false)
    set({ accessToken, user, until: Date.now() + expiresIn * 1000 })
  }
  return (
    <Context.Provider
      value={{
        client,
        user: session?.user,
        signIn,
        expired,
        logout: () => set(null),
      }}
    >
      {children}
    </Context.Provider>
  )
}
