import { BrowserRouter, Routes, Route, Link } from 'react-router-dom'
import { Session } from './Session'
import Layout, { Guard } from './Layout'
import Home from './Home'
import Account from './Account'
import Events from './Events'
import Bookings from './Bookings'
import Admin from './Admin'

export default function App() {
  return (
    <BrowserRouter>
      <Session>
        <Routes>
          <Route element={<Layout />}>
            <Route index element={<Home />} />
            <Route path="login" element={<Account key="login" />} />
            <Route
              path="register"
              element={<Account key="register" register />}
            />
            <Route
              path="events"
              element={
                <Guard>
                  <Events />
                </Guard>
              }
            />
            <Route
              path="bookings"
              element={
                <Guard>
                  <Bookings />
                </Guard>
              }
            />
            <Route
              path="admin"
              element={
                <Guard admin>
                  <Admin />
                </Guard>
              }
            />
            <Route
              path="*"
              element={
                <section className="wrap section">
                  <h1>Page not found</h1>
                  <Link to="/">Return home</Link>
                </section>
              }
            />
          </Route>
        </Routes>
      </Session>
    </BrowserRouter>
  )
}
