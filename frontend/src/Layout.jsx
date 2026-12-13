import { startTransition, useState, useEffect } from 'react'
import { Ticket, Menu, X, LogOut } from 'lucide-react'
import {
  Link,
  NavLink,
  useLocation,
  Outlet,
  Navigate,
  useNavigate,
} from 'react-router-dom'
import { useSession } from './Session'
export function Guard({ admin = false, children }) {
  const { user } = useSession(),
    loc = useLocation()
  if (!user)
    return (
      <Navigate
        to="/login"
        replace
        state={{ from: loc.pathname + loc.search }}
      />
    )
  return admin && user.role !== 'ADMIN' ? (
    <Navigate to="/events" replace />
  ) : (
    children
  )
}
function Brand() {
  return (
    <Link className="brand" to="/">
      <Ticket />
      Event<span>Craft</span>
    </Link>
  )
}
export default function Layout() {
  const { user, logout } = useSession(),
    loc = useLocation(),
    navigate = useNavigate()
  const [open, set] = useState(false)
  useEffect(() => {
    set(false)
    if (loc.hash) document.getElementById(loc.hash.slice(1))?.scrollIntoView()
    else document.documentElement.scrollTop = 0
  }, [loc])
  return (
    <>
      <a className="skip" href="#main">
        Skip to content
      </a>
      <header onKeyDown={(event) => {
        if (event.key === 'Escape' && open) {
          set(false)
          event.currentTarget.querySelector('.menu').focus()
        }
      }}>
        <div className="wrap row">
          {loc.pathname === '/' ? (
            <h1>
              <Brand />
            </h1>
          ) : (
            <Brand />
          )}
          <nav
            className={open ? 'open' : ''}
            id="links"
            onClick={() => set(false)}
          >
            {user ? (
              <>
                <NavLink to="/events">Discover</NavLink>
                <NavLink to="/bookings">My bookings</NavLink>
                {user.role === 'ADMIN' && (
                  <NavLink to="/admin">Dashboard</NavLink>
                )}
              </>
            ) : (
              <>
                <NavLink to="/" end>
                  Home
                </NavLink>
                <Link to="/#categories">Categories</Link>
                <Link to="/#how">How it works</Link>
              </>
            )}
          </nav>
          <div className="actions">
            {user ? (
              <>
                <span className="username">{user.name}</span>
                <button
                  className="plain"
                  onClick={() => {
                    // Clear the session in the same transition as leaving the guarded route.
                    startTransition(() => {
                      logout()
                      navigate('/', { replace: true })
                    })
                  }}
                >
                  Log out <LogOut />
                </button>
              </>
            ) : (
              <>
                <Link to="/login">Log in</Link>
                <Link className="btn" to="/register">
                  Sign up
                </Link>
              </>
            )}
            <button
              className="icon menu"
              aria-label="Navigation"
              aria-controls="links"
              aria-expanded={open}
              onClick={() => {
                set(!open)
                if (!open) requestAnimationFrame(() => document.querySelector('#links a')?.focus())
              }}
            >
              {open ? <X /> : <Menu />}
            </button>
          </div>
        </div>
      </header>
      <main id="main">
        <Outlet />
      </main>
      <footer>
        <div className="wrap row">
          <Brand />
          <small>© 2026 EventCraft</small>
          <Link to="/events">Explore events</Link>
        </div>
      </footer>
    </>
  )
}
