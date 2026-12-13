import { useEffect, useRef, useState, useId } from 'react'
import { X, CalendarDays, MapPin, Ticket, LoaderCircle } from 'lucide-react'

export const quantity = (n, noun) => n + ' ' + noun + (n === 1 ? '' : 's')

export const date = (value) =>
  new Date(value).toLocaleString('en-IN', {
    dateStyle: 'medium',
    timeStyle: 'short',
  })
export const pricePattern = /^\d{1,17}(\.\d{1,2})?$/
export function paise(value) {
  const [amount, fraction = ''] = String(value).split('.')
  return BigInt(amount) * 100n + BigInt(fraction.padEnd(2, '0'))
}
export function money(price, count = 1) {
  const value = paise(price) * BigInt(count)
  return (
    '₹' +
    (value / 100n).toLocaleString('en-IN') +
    '.' +
    String(value % 100n).padStart(2, '0')
  )
}
export function Field({ label, ...props }) {
  const id = useId()
  return (
    <label htmlFor={id}>
      {label}
      <input id={id} {...props} />
    </label>
  )
}
export function ErrorNote({ message }) {
  return (
    message && (
      <p role="alert" className="error">
        {message}
      </p>
    )
  )
}
export function useAction() {
  const [busy, set] = useState(false),
    [error, fail] = useState('')
  const lock = useRef(false)
  async function run(task, onError) {
    if (lock.current) return
    lock.current = true
    set(true)
    fail('')
    try {
      await task()
    } catch (e) {
      fail(e.message)
      onError?.(e)
    } finally {
      lock.current = false
      set(false)
    }
  }
  return { busy, error, fail, run }
}
export function Modal({ title, close, busy, children }) {
  const ref = useRef()
  useEffect(() => {
    const previous = document.activeElement,
      modal = ref.current
    modal.showModal()
    return () => {
      modal.close()
      previous?.focus()
    }
  }, [])
  return (
    <dialog
      ref={ref}
      aria-labelledby="dialog-title"
      onCancel={(e) => {
        e.preventDefault()
        if (!busy) close()
      }}
    >
      <div className="row">
        <h2 id="dialog-title">{title}</h2>
        <button
          className="icon"
          disabled={busy}
          aria-label="Close"
          onClick={close}
        >
          <X />
        </button>
      </div>
      {children}
    </dialog>
  )
}
export function useRows(load, key = '', delay = 0) {
  const [items, set] = useState([]),
    [error, fail] = useState(''),
    [loading, wait] = useState(true),
    [version, refresh] = useState(0)
  const reload = () => refresh((v) => v + 1)
  useEffect(() => {
    const controller = new AbortController()
    wait(true)
    fail('')
    const timer = setTimeout(async () => {
      try {
        const data = await load(controller.signal)
        if (!controller.signal.aborted) set(data)
      } catch (e) {
        if (!controller.signal.aborted) fail(e.message)
      } finally {
        if (!controller.signal.aborted) wait(false)
      }
    }, delay)
    return () => {
      clearTimeout(timer)
      controller.abort()
    }
  }, [key, version])
  return { items, error, loading, reload, set }
}
export function Results({ rows, empty, children }) {
  if (rows.loading)
    return (
      <p className="state" role="status">
        <LoaderCircle className="spin" /> Loading… The server may be starting up.
      </p>
    )
  if (rows.error)
    return (
      <div className="state">
        <ErrorNote message={rows.error} />
        <button onClick={rows.reload}>Retry</button>
      </div>
    )
  return rows.items.length ? (
    children
  ) : (
    <div className="state">
      <Ticket />
      <h2>{empty}</h2>
    </div>
  )
}
export function Details({ time, venue }) {
  return (
    <div className="details">
      <span>
        <CalendarDays />
        {date(time)}
      </span>
      <span>
        <MapPin />
        {venue}
      </span>
    </div>
  )
}
export function useNow() {
  const [now, set] = useState(Date.now)
  useEffect(() => {
    const id = setInterval(() => set(Date.now()), 1000)
    return () => clearInterval(id)
  }, [])
  return now
}
