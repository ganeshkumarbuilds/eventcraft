import { useState } from 'react'
import { Link, useLocation, useSearchParams } from 'react-router-dom'
import { SlidersHorizontal, Search, CheckCircle2 } from 'lucide-react'
import { artwork } from './Home'
import { useSession } from './Session'
import {
  pricePattern,
  quantity,
  paise,
  money,
  Details,
  Modal,
  ErrorNote,
  Field,
  useAction,
  useNow,
  useRows,
  Results,
} from './common'

function query(filters) {
  const params = Object.fromEntries(
    Object.entries(filters)
      .map(([k, v]) => [k, v.trim()])
      .filter(([, v]) => v),
  )
  const { minPrice, maxPrice, startDate, endDate } = params
  if ([minPrice, maxPrice].some((v) => v && !pricePattern.test(v)))
    return { error: 'Enter a nonnegative price with up to two decimal places.' }
  if (minPrice && maxPrice && paise(minPrice) > paise(maxPrice))
    return { error: 'Minimum price exceeds maximum.' }
  if (startDate && endDate && startDate > endDate)
    return { error: 'End date must follow start date.' }
  if (startDate)
    params.startDate = new Date(startDate + 'T00:00:00').toISOString()
  if (endDate)
    params.endDate = new Date(endDate + 'T23:59:59.999')
      .toISOString()
      .replace('.999Z', '.999999Z')
  return { params }
}
function availability(event, now) {
  if (!event || !(Date.parse(event.dateTime) > now)) return 'Started'
  if (!Number.isInteger(event.seatsAvailable) || event.seatsAvailable < 1)
    return 'Sold out'
}
function Reserve({ event, close, refresh, now, loading }) {
  const { client } = useSession()
  const [amount, set] = useState('1'),
    [receipt, confirm] = useState()
  const { busy, error, run } = useAction()
  const valid =
    !loading &&
    !availability(event, now) &&
    /^[1-9]\d*$/.test(amount) &&
    +amount <= event.seatsAvailable
  function book() {
    if (valid)
      run(
        async () => {
          confirm(await client.book(event.id, +amount))
          refresh()
        },
        (e) => {
          if ([404, 409].includes(e.status)) refresh()
        },
      )
  }
  return (
    <Modal
      title={receipt ? 'Booking confirmed' : 'Book tickets'}
      close={close}
      busy={busy}
    >
      <div className="stack">
        {receipt ? (
          <>
            <CheckCircle2 />
            <h3>{receipt.eventName}</h3>
            <p>
              Booking #{receipt.id} · {quantity(receipt.tickets, 'ticket')}
            </p>
            <strong>Total {money(receipt.totalPrice)}</strong>
            <Link className="btn" to="/bookings">
              My bookings
            </Link>
          </>
        ) : (
          <>
            <ErrorNote message={error} />
            {event ? (
              <>
                <h3>{event.name}</h3>
                <Details time={event.dateTime} venue={event.venue} />
                <p>
                  {money(event.ticketPrice)} each · {event.seatsAvailable}{' '}
                  available
                </p>
                <Field
                  label="Tickets"
                  type="number"
                  min="1"
                  max={event.seatsAvailable}
                  value={amount}
                  onChange={(e) => set(e.target.value)}
                />
                <strong>
                  Estimated total{' '}
                  {valid ? money(event.ticketPrice, amount) : '—'}
                </strong>
                <small>
                  Enter a whole number within availability. Final price
                  and availability are confirmed by the server.
                </small>
                <button onClick={book} disabled={!valid || busy}>
                  {busy ? 'Booking…' : 'Confirm booking'}
                </button>
              </>
            ) : (
              <p>This event is no longer listed.</p>
            )}
          </>
        )}
      </div>
    </Modal>
  )
}
export default function Events() {
  const { state } = useLocation()
  const { client } = useSession(),
    [search, update] = useSearchParams()
  const [filters, set] = useState(() => ({
    category: search.get('category') || '',
  }))
  const [expanded, toggle] = useState(!!filters.category),
    [selected, select] = useState(null)
  const { params, error } = query(filters)
  const rows = useRows(
    (signal) => (error ? [] : client.events(params, signal)),
    JSON.stringify(filters),
    Object.values(filters).some(Boolean) ? 300 : 0,
  )
  const now = useNow()
  function field(name, label, type = 'text') {
    return (
      <Field
        label={label}
        type={type}
        value={filters[name] || ''}
        onChange={(e) => set({ ...filters, [name]: e.target.value })}
      />
    )
  }
  return (
    <section className="wrap section">
      <h1>Discover events</h1>
      {state?.welcome && (
        <p role="status">Welcome to EventCraft! Your account is ready.</p>
      )}
      <p>Find upcoming experiences that fit your plans.</p>
      <div className="panel filters">
        <div className="row">
          <div className="search">
            <Search />
            <input
              type="search"
              placeholder="Search events"
              aria-label="Search events"
              value={filters.name || ''}
              onChange={(e) => set({ ...filters, name: e.target.value })}
            />
          </div>
          <button
            className="outline"
            aria-expanded={expanded}
            onClick={() => toggle(!expanded)}
          >
            <SlidersHorizontal /> Filters
          </button>
        </div>
        {expanded && (
          <div className="grid3">
            {field('category', 'Category')}
            {field('venue', 'Venue')}
            {field('startDate', 'Start date', 'date')}
            {field('endDate', 'End date', 'date')}
            {field('minPrice', 'Minimum price')}
            {field('maxPrice', 'Maximum price')}
          </div>
        )}
        <ErrorNote message={error} />
      </div>
      <div className="row results">
        <strong>
          {!rows.loading &&
            !rows.error &&
            !error &&
            quantity(rows.items.length, 'event')}
        </strong>
        <button
          className="plain"
          onClick={() => {
            set({})
            update({})
          }}
        >
          Clear filters
        </button>
      </div>
      {!error && (
        <Results rows={rows} empty="No matching events">
          <div className="grid3">
            {rows.items.map((event) => {
              const unavailable = availability(event, now)
              return (
                <article key={event.id} className="panel stack">
                  <div className="row">
                    <div className="actions">
                      {artwork(event.category)}
                      {event.category}
                    </div>
                    <small>{event.eventCode}</small>
                  </div>
                  <h2>{event.name}</h2>
                  <Details time={event.dateTime} venue={event.venue} />
                  <div className="row">
                    <strong>{money(event.ticketPrice)}</strong>
                    <small>{quantity(event.seatsAvailable, 'seat')} available</small>
                  </div>
                  <button
                    disabled={!!unavailable}
                    onClick={() => select(event.id)}
                  >
                    {unavailable || 'Book tickets'}
                  </button>
                </article>
              )
            })}
          </div>
        </Results>
      )}
      {selected !== null && (
        <Reserve
          now={now}
          event={rows.items.find((e) => e.id === selected)}
          loading={rows.loading || !!rows.error}
          refresh={rows.reload}
          close={() => select(null)}
        />
      )}
    </section>
  )
}
