import { useState } from 'react'
import { Plus, CalendarDays, Armchair, TicketX } from 'lucide-react'
import { useSession } from './Session'
import {
  pricePattern,
  quantity,
  money,
  Details,
  Modal,
  Field,
  ErrorNote,
  useAction,
  useRows,
  Results,
} from './common'

function localTime(value) {
  if (!value) return ''
  const date = new Date(value)
  return new Date(+date - date.getTimezoneOffset() * 60000)
    .toISOString()
    .slice(0, -1)
}
const fields = {
  eventCode: 'Event code',
  name: 'Event name',
  venue: 'Venue',
  category: 'Category',
}
function Manage({ mode, event, close, done }) {
  const { client } = useSession()
  const { busy, error, run } = useAction()
  const create = mode === 'Create event',
    remove = mode === 'Delete',
    add = mode === 'Add seats'
  function submit(e) {
    e.preventDefault()
    const values = Object.fromEntries(new FormData(e.currentTarget))
    run(async () => {
      if (remove) await client.remove(event.id)
      else if (add) await client.add(event.id, Number(values.seats))
      else {
        for (const key in fields) {
          values[key] = values[key].trim()
          if (!values[key]) throw new Error(fields[key] + ' is required.')
        }
        if (!pricePattern.test(values.ticketPrice))
          throw new Error(
            'Use up to 17 digits and two decimal places for price.',
          )
        values.dateTime =
          event.dateTime && new Date(values.dateTime).getTime() === Date.parse(event.dateTime)
            ? event.dateTime
            : new Date(values.dateTime).toISOString()
        if (create) {
          values.seatsAvailable = Number(values.seatsAvailable)
          await client.create(values)
        } else await client.edit(event.id, values)
      }
      done(
        remove
          ? 'Event deleted.'
          : add
            ? 'Seats added.'
            : create
              ? 'Event created.'
              : 'Event updated.',
      )
    })
  }
  return (
    <Modal title={mode} close={close} busy={busy}>
      <form onSubmit={submit} className="stack">
        {!create && (
          <p>
            {event.name} · {quantity(event.seatsAvailable, 'seat')} available
          </p>
        )}
        {remove ? (
          <p>
            This permanently removes the event. Events with booking history
            cannot be deleted.
          </p>
        ) : add ? (
          <Field
            name="seats"
            label="Additional seats"
            type="number"
            min="1"
            max={2147483647 - event.seatsAvailable}
            required
          />
        ) : (
          <>
            <div className="pair">
              {Object.entries(fields).map(([key, label]) => (
                <Field
                  key={key}
                  label={label}
                  name={key}
                  defaultValue={event[key]}
                  required
                />
              ))}
            </div>
            <Field
              label="Date and time"
              name="dateTime"
              type="datetime-local"
              step="any"
              defaultValue={localTime(event.dateTime)}
              required
            />
            <small>
              Local time · {Intl.DateTimeFormat().resolvedOptions().timeZone}
            </small>
            <Field
              label="Ticket price"
              name="ticketPrice"
              inputMode="decimal"
              placeholder="INR"
              defaultValue={event.ticketPrice}
              required
            />
            {create && (
              <Field
                label="Available seats"
                type="number"
                min="0"
                max="2147483647"
                name="seatsAvailable"
                required
              />
            )}
          </>
        )}
        <ErrorNote message={error} />
        <button className={remove ? 'danger' : ''} disabled={busy}>
          {busy
            ? 'Saving…'
            : remove
              ? 'Confirm deletion'
              : add
                ? 'Confirm addition'
                : 'Save event'}
        </button>
      </form>
    </Modal>
  )
}
export default function Admin() {
  const { client } = useSession(),
    rows = useRows((signal) => client.events({}, signal))
  const [action, show] = useState(),
    [notice, notify] = useState(''),
    [filter, set] = useState('')
  const visible = rows.items.filter((event) =>
    ['name', 'venue', 'category', 'eventCode'].some((k) =>
      event[k].toLowerCase().includes(filter.toLowerCase().trim()),
    ),
  )
  const summaries = [
    [CalendarDays, 'Upcoming events', rows.items.length],
    [
      Armchair,
      'Available seats',
      rows.items.reduce((n, e) => n + e.seatsAvailable, 0),
    ],
    [TicketX, 'Sold out', rows.items.filter((e) => !e.seatsAvailable).length],
  ]
  function start(mode, event = {}) {
    notify('')
    show({ mode, event })
  }
  return (
    <section className="wrap section">
      <div className="row">
        <h1>Event dashboard</h1>
        <button onClick={() => start('Create event')}>
          <Plus />
          Create event
        </button>
      </div>
      <p>Manage upcoming events only.</p>
      {!rows.loading && !rows.error && (
        <div className="grid3 overview">
          {summaries.map(([Icon, title, n]) => (
            <div key={title} className="panel row">
              <Icon />
              {title}
              <strong>{n}</strong>
            </div>
          ))}
        </div>
      )}
      <input
        type="search"
        aria-label="Filter events"
        placeholder="Filter by event, code, venue or category"
        value={filter}
        onChange={(e) => set(e.target.value)}
      />
      {notice && <p role="status">{notice}</p>}
      <Results rows={rows} empty="No upcoming events">
        {!visible.length && <p>No matching events.</p>}
        {visible.map((event) => (
          <article key={event.id} className="panel management">
            <div>
              <small>
                {event.eventCode} · {event.category}
              </small>
              <h2>{event.name}</h2>
            </div>
            <Details time={event.dateTime} venue={event.venue} />
            <div>
              <strong>{money(event.ticketPrice)}</strong>
              <p>{event.seatsAvailable} seats</p>
            </div>
            <div className="actions">
              {['Edit', 'Add seats', 'Delete'].map((mode) => (
                <button
                  key={mode}
                  disabled={
                    mode === 'Add seats' && event.seatsAvailable === 2147483647
                  }
                  className={'outline ' + (mode === 'Delete' ? 'danger' : '')}
                  onClick={() => start(mode, event)}
                >
                  {mode}
                </button>
              ))}
            </div>
          </article>
        ))}
      </Results>
      {action && (
        <Manage
          {...action}
          close={() => show(null)}
          done={(msg) => {
            notify(msg)
            show(null)
            rows.reload()
          }}
        />
      )}
    </section>
  )
}
