import {
  render,
  screen,
  fireEvent,
  waitFor,
  within,
} from '@testing-library/react'
import { test, expect, beforeEach } from 'vitest'
import axios from 'axios'
import App from './App'

const show = {
  id: 4,
  eventCode: 'LIVE',
  name: 'Sonic Bloom',
  category: 'Music',
  venue: 'Bay Hall',
  dateTime: '2099-01-01T12:00:00Z',
  ticketPrice: 19.95,
  seatsAvailable: 3,
}
const ticket = {
  id: 8,
  eventId: 4,
  eventName: show.name,
  eventDateTime: show.dateTime,
  category: show.category,
  venue: show.venue,
  totalPrice: 39.9,
  tickets: 2,
  status: 'CONFIRMED',
  bookedAt: '2026-01-01T12:00:00Z',
}
const session = {
  accessToken: 'test-only',
  expiresIn: 3600,
  user: { name: 'Sam', role: 'USER' },
}
let requests, respond
beforeEach(() => {
  sessionStorage.clear()
  requests = []
  respond = () => [200, [show]]
  HTMLDialogElement.prototype.showModal = function () {
    this.open = true
  }
  HTMLDialogElement.prototype.close = function () {
    this.open = false
  }
})
function open(path, role = 'USER', expired = false) {
  history.replaceState(null, '', path)
  if (role)
    sessionStorage.setItem(
      'eventcraft',
      JSON.stringify({
        ...session,
        user: { ...session.user, role },
        until: Date.now() + (expired ? -1 : 60000),
      }),
    )
  axios.defaults.adapter = async (config) => {
    const req = {
      method: config.method,
      url: config.url,
      params: config.params,
      body: config.data && JSON.parse(config.data),
      auth: config.headers.Authorization,
    }
    requests.push(req)
    const [status, data] = await respond(req)
    if (status >= 400) throw { response: { status, data }, config }
    return { data, status, config, headers: {} }
  }
  render(<App />)
}
const button = (name) => screen.getByRole('button', { name })
const click = (name) => fireEvent.click(button(name))
const fill = (label, value) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } })
const loaded = () => screen.findByText(show.name)

test('discovery shortcuts use the exact catalogue categories', () => {
  open('/', null)
  for (const category of ['Concert', 'Conference', 'Sports', 'Theatre',
    'Workshop', 'Exhibition', 'Festival', 'Networking']) {
    expect(screen.getByRole('link', { name: category }))
      .toHaveAttribute('href', '/events?category=' + category)
  }
})

test('a slow read explains startup and offers a bounded manual retry', async () => {
  respond = () => { throw Object.assign(new Error(), { code: 'ECONNABORTED' }) }
  open('/events')
  expect(screen.getByRole('status')).toHaveTextContent(/starting/i)
  expect(await screen.findByRole('alert')).toHaveTextContent(/taking longer/i)
  expect(button('Retry')).toBeEnabled()
  expect(requests).toHaveLength(1)
})

test('an uncertain booking tells the customer to check history before retrying', async () => {
  respond = r => {
    if (r.method === 'post') throw Object.assign(new Error(), { code: 'ERR_NETWORK' })
    return [200, [show]]
  }
  open('/events')
  await loaded()
  click('Book tickets')
  click('Confirm booking')
  expect(await screen.findByRole('alert')).toHaveTextContent(/check my bookings/i)
  expect(requests.filter(r => r.method === 'post')).toHaveLength(1)
})

test('a second click cannot submit a pending reservation again', async () => {
  const pending = Promise.withResolvers()
  respond = r => r.method === 'post' ? pending.promise : [200, [show]]
  open('/events')
  await loaded()
  click('Book tickets')
  const submit = button('Confirm booking')
  fireEvent.click(submit)
  expect(submit).toBeDisabled()
  fireEvent.click(submit)
  pending.resolve([201, ticket])
  await screen.findByText('Booking confirmed')
  expect(requests.filter(r => r.method === 'post')).toHaveLength(1)
})

test('registration conflict keeps the form available for correction', async () => {
  respond = () => [409, {detail: 'Email already registered.'}]
  open('/register', null)
  fill('Name', 'Sam')
  fill('Email', 'sam@example.test')
  fill('Password', 'sample input only')
  fill('Confirm password', 'sample input only')
  click('Create account')
  expect(await screen.findByRole('alert')).toHaveTextContent('Email already registered.')
  expect(button('Create account')).toBeEnabled()
  expect(requests.map(r => r.url)).toEqual(['/auth/register'])
})

test('registration signs in once and opens events with a welcome and bearer token', async () => {
  const registration = Promise.withResolvers()
  const login = Promise.withResolvers()
  respond = r => {
    if (r.url === '/auth/register') return registration.promise
    if (r.url === '/auth/login') return login.promise
    return [200, [show]]
  }
  open('/register', null)
  fill('Name', 'Sam')
  fill('Email', 'sam@example.test')
  fill('Password', 'sample input only')
  fill('Confirm password', 'sample input only')
  const submit = button('Create account')
  fireEvent.click(submit)
  expect(submit).toBeDisabled()
  fireEvent.submit(submit.form)
  registration.resolve([201, session.user])
  await waitFor(() => expect(requests[1]?.url).toBe('/auth/login'))
  expect(submit).toBeDisabled()
  fireEvent.submit(submit.form)
  expect(requests[1].body).toEqual({email: 'sam@example.test', password: 'sample input only'})
  login.resolve([200, session])
  await loaded()
  expect(location.pathname).toBe('/events')
  expect(screen.getByText(/welcome to eventcraft/i)).toBeVisible()
  expect(requests.map(r => r.url)).toEqual(['/auth/register', '/auth/login', '/events'])
  expect(requests[2].auth).toBe('Bearer test-only')
  expect(JSON.parse(sessionStorage.getItem('eventcraft')).accessToken).toBe(session.accessToken)
  expect(JSON.stringify([sessionStorage, localStorage, history.state])).not.toContain('sample input only')
})

test('keeps the last paise of a large stored total from the raw JSON response', async () => {
  const raw = JSON.stringify([ticket]).replace('39.9', '99999999999999999.99')
  respond = () => [200, raw]
  open('/bookings')
  await loaded()
  expect(screen.getByText('₹99,99,99,99,99,99,99,999.99')).toBeVisible()
})

const dialog = () => within(screen.getByRole('dialog'))
const login = () => {
  fill('Email', 'sam@example.test')
  fill('Password', 'sample input only')
  click('Log in')
}
test.each([
  ['/events', null],
  ['/bookings', 'USER'],
])('guards %s against absent or expired sessions', (path, role) => {
  open(path, role, true)
  expect(button('Log in')).toBeVisible()
  expect(requests).toHaveLength(0)
})
test('ordinary users cannot open administration', async () => {
  open('/admin')
  await loaded()
  expect(location.pathname).toBe('/events')
  expect(screen.queryByText('Create event')).toBeNull()
})
test('registration checks unicode length, byte limit and confirmation before posting only approved fields', async () => {
  respond = r => r.url === '/auth/register' ? [201, session.user] : [503, {}]
  open('/register', null)
  fill('Name', 'Sam')
  fill('Email', 'sam@example.test')
  for (const value of ['😀'.repeat(11), '😀'.repeat(19), 'password sample']) {
    fill('Password', value)
    fill('Confirm password', value === 'password sample' ? 'other' : value)
    click('Create account')
    expect(screen.getByRole('alert')).toBeVisible()
  }
  expect(requests).toHaveLength(0)
  fill('Confirm password', 'password sample')
  click('Create account')
  await screen.findByText(/account created/i)
  expect(requests[0].body).toEqual({
    name: 'Sam',
    email: 'sam@example.test',
    password: 'password sample',
  })
})
test('failed automatic login leaves the new account ready for manual login', async () => {
  respond = r => r.url === '/auth/register' ? [201, session.user] : [401, {}]
  open('/register', null)
  fill('Name', 'Sam')
  fill('Email', 'sam@example.test')
  fill('Password', 'sample input only')
  fill('Confirm password', 'sample input only')
  click('Create account')
  await screen.findByText(/account created.*log in/i)
  expect(requests.map(r => r.url)).toEqual(['/auth/register', '/auth/login'])
  expect(location.pathname).toBe('/login')
  expect(screen.getByLabelText('Password')).toHaveValue('')
  expect(button('Log in')).toBeEnabled()
  expect(sessionStorage.getItem('eventcraft')).toBeNull()
})
test('login rejects invalid credentials then restores destination with bearer authentication', async () => {
  respond = (r) =>
    r.url.endsWith('/login')
      ? requests.length === 1
        ? [401, { detail: 'Invalid credentials.' }]
        : [200, session]
      : [200, [ticket]]
  open('/bookings', null)
  login()
  await screen.findByText('Invalid credentials.')
  login()
  await loaded()
  expect(requests.at(-1).auth).toBe('Bearer test-only')
  expect(location.pathname).toBe('/bookings')
  click('Log out')
  expect(sessionStorage.getItem('eventcraft')).toBeNull()
})
test('explicit logout leaves the protected route without saving a return destination', async () => {
  respond = () => [200, [ticket]]
  open('/bookings')
  await loaded()
  click('Log out')
  await screen.findByRole('link', { name: 'Home' })
  await waitFor(() => expect(location.pathname).toBe('/'))
  expect(sessionStorage.getItem('eventcraft')).toBeNull()
  expect(history.state?.usr?.from).toBeUndefined()
})
test('server 401 clears the active session', async () => {
  respond = () => [401, {}]
  open('/events')
  await screen.findByRole('button', { name: 'Log in' })
  expect(sessionStorage.getItem('eventcraft')).toBeNull()
})
test('search sends only populated filters and inclusive local dates', async () => {
  open('/events')
  await loaded()
  fill('Search events', 'Sonic')
  click(/Filters/)
  fill('Venue', 'Bay')
  fill('Category', 'Music')
  fill('End date', '2099-01-01')
  await waitFor(() =>
    expect(requests.at(-1).params).toEqual({
      name: 'Sonic',
      category: 'Music',
      venue: 'Bay',
      endDate: new Date(2099, 0, 1, 23, 59, 59, 999)
        .toISOString()
        .replace('.999Z', '.999999Z'),
    }),
  )
  expect(requests.at(-1).url).toMatch(/events\/search$/)
})
test('sold out and started events cannot be booked', async () => {
  respond = () => [
    200,
    [
      { ...show, seatsAvailable: 0 },
      { ...show, id: 9, name: 'Past', dateTime: ticket.bookedAt },
    ],
  ]
  open('/events')
  await loaded()
  expect(button('Sold out')).toBeDisabled()
  expect(button('Started')).toBeDisabled()
})
test('limits tickets and confirms the returned total', async () => {
  respond = (r) =>
    r.method === 'post' ? [201, { ...ticket, totalPrice: 44.5 }] : [200, [show]]
  open('/events')
  await loaded()
  click('Book tickets')
  for (const n of ['0', '4', '1.5']) {
    fill('Tickets', n)
    expect(button('Confirm booking')).toBeDisabled()
  }
  fill('Tickets', '2')
  click('Confirm booking')
  await screen.findByText(/44\.50/)
  expect(requests[1].body).toEqual({ tickets: 2 })
  await waitFor(() => expect(requests).toHaveLength(3))
})
test('booking conflict updates availability', async () => {
  respond = (r) =>
    r.method === 'post'
      ? [409, { detail: 'Not enough seats available.' }]
      : [200, [{ ...show, seatsAvailable: requests.length === 1 ? 3 : 1 }]]
  open('/events')
  await loaded()
  click('Book tickets')
  click('Confirm booking')
  await screen.findByText('Not enough seats available.')
  await waitFor(() =>
    expect(screen.getByLabelText('Tickets')).toHaveAttribute('max', '1'),
  )
})
test('only future confirmed bookings allow cancellation and require confirmation', async () => {
  respond = (r) =>
    r.method === 'post'
      ? [200, { ...ticket, status: 'CANCELLED' }]
      : [
          200,
          [
            {
              ...ticket,
              status: requests.length > 1 ? 'CANCELLED' : 'CONFIRMED',
            },
            {
              ...ticket,
              id: 9,
              eventName: 'Old',
              eventDateTime: ticket.bookedAt,
            },
            { ...ticket, id: 10, eventName: 'Void', status: 'CANCELLED' },
          ],
        ]
  open('/bookings')
  await loaded()
  click('Cancel booking')
  expect(requests).toHaveLength(1)
  fireEvent.click(dialog().getByText('Confirm cancellation'))
  await screen.findByText(/booking cancelled/i)
  expect(requests[1].url).toMatch(/bookings\/8\/cancel$/)
  expect(screen.queryByRole('button', { name: 'Cancel booking' })).toBeNull()
})
test('loading and safe errors allow retry', async () => {
  respond = () =>
    requests.length === 1
      ? [500, { detail: 'java.sql.SQLException' }]
      : [200, [show]]
  open('/events')
  expect(screen.getByText(/Loading/)).toBeVisible()
  await screen.findByRole('alert')
  expect(screen.queryByText(/SQLException/)).toBeNull()
  click('Retry')
  await loaded()
})
test('admin creates a free event with zero seats', async () => {
  open('/admin', 'ADMIN')
  await loaded()
  click('Create event')
  for (const [key, value] of Object.entries({
    'Event code': 'W',
    'Event name': 'Workshop',
    Venue: 'Hall',
    Category: 'Art',
    'Date and time': '2099-01-01T10:00',
    'Ticket price': '0',
    'Available seats': '0',
  }))
    fill(key, value)
  click('Save event')
  await waitFor(() =>
    expect(requests[1].body).toMatchObject({
      eventCode: 'W',
      seatsAvailable: 0,
      dateTime: new Date(2099, 0, 1, 10).toISOString(),
    }),
  )
})
test('admin edits metadata without writing inventory', async () => {
  open('/admin', 'ADMIN')
  await loaded()
  click('Edit')
  fill('Event name', 'Updated')
  click('Save event')
  await waitFor(() => expect(requests[1].method).toBe('put'))
  expect(requests[1].body.name).toBe('Updated')
  expect(requests[1].body).not.toHaveProperty('seatsAvailable')
})
test('admin adds a positive seat quantity', async () => {
  open('/admin', 'ADMIN')
  await loaded()
  click('Add seats')
  fill('Additional seats', '5')
  click('Confirm addition')
  await waitFor(() => expect(requests[1].body).toEqual({ seats: 5 }))
})
test('admin keeps referenced event on delete conflict', async () => {
  respond = (r) =>
    r.method === 'delete'
      ? [409, { detail: 'Booking history prevents event deletion.' }]
      : [200, [show]]
  open('/admin', 'ADMIN')
  await loaded()
  click('Delete')
  click('Confirm deletion')
  await screen.findByText('Booking history prevents event deletion.')
  expect(screen.getAllByText(show.name).length).toBeGreaterThan(0)
})
