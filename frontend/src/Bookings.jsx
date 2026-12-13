import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useSession } from './Session'
import {
  money,
  quantity,
  date,
  Details,
  Modal,
  ErrorNote,
  useAction,
  useRows,
  Results,
  useNow,
} from './common'
export default function Bookings() {
  const { client } = useSession(),
    rows = useRows(client.history)
  const [filter, set] = useState('All'),
    [chosen, choose] = useState(),
    [notice, notify] = useState('')
  const { run, busy, error, fail } = useAction(),
    now = useNow()
  const visible = (key) =>
    rows.items.filter((b) => key === 'All' || b.status === key.toUpperCase())
  function cancel() {
    run(
      async () => {
        const updated = await client.cancel(chosen.id)
        rows.set((items) =>
          items.map((b) => (b.id === updated.id ? updated : b)),
        )
        choose(null)
        notify('Booking cancelled. Seats restored.')
        set('All')
        rows.reload()
      },
      () => rows.reload(),
    )
  }
  return (
    <section className="wrap section">
      <div className="row">
        <h1>My bookings</h1>
        <Link to="/events">Explore events</Link>
      </div>
      <div className="tabs">
        {['All', 'Confirmed', 'Cancelled'].map((key) => (
          <button
            className="outline"
            key={key}
            aria-pressed={filter === key}
            onClick={() => set(key)}
          >
            {key} ({visible(key).length})
          </button>
        ))}
      </div>
      {notice && <p role="status">{notice}</p>}
      <Results rows={rows} empty="No bookings yet">
        {!visible(filter).length && <p>No bookings in this view.</p>}
        <div className="grid3">
          {visible(filter).map((b) => (
            <article key={b.id} className="panel stack">
              <div className="row">
                <small>
                  #{b.id} · {b.category}
                </small>
                <span className={'badge ' + b.status}>{b.status}</span>
              </div>
              <h2>{b.eventName}</h2>
              <Details time={b.eventDateTime} venue={b.venue} />
              <div className="row">
                <span>{quantity(b.tickets, 'ticket')}</span>
                <strong>{money(b.totalPrice)}</strong>
              </div>
              <small>Booked {date(b.bookedAt)}</small>
              {b.status === 'CONFIRMED' &&
                Date.parse(b.eventDateTime) > now && (
                  <button
                    className="outline danger"
                    onClick={() => {
                      choose(b)
                      notify('')
                      fail('')
                    }}
                  >
                    Cancel booking
                  </button>
                )}
            </article>
          ))}
        </div>
      </Results>
      {chosen && (
        <Modal title="Cancel booking?" close={() => choose(null)} busy={busy}>
          <div className="stack">
            <p>
              Release {quantity(chosen.tickets, 'ticket')} for {chosen.eventName}? This
              cannot be undone.
            </p>
            <ErrorNote message={error} />
            <button
              className="danger"
              disabled={busy || Date.parse(chosen.eventDateTime) <= now}
              onClick={cancel}
            >
              Confirm cancellation
            </button>
            <button
              className="outline"
              disabled={busy}
              onClick={() => choose(null)}
            >
              Keep booking
            </button>
          </div>
        </Modal>
      )}
    </section>
  )
}
