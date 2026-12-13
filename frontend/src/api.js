import axios from 'axios'

function connectionMessage(method, url) {
  if (method === 'get' || url === '/auth/login')
    return 'EventCraft is taking longer than expected. Check your connection and try again in a minute.'
  if (url === '/auth/register')
    return 'Registration could not be confirmed. Try logging in before registering again.'
  if (url.endsWith('/book') || url.endsWith('/cancel'))
    return 'The request could not be confirmed. Check My bookings before trying again.'
  return 'The change could not be confirmed. Refresh the dashboard before trying again.'
}

export function api(session, expire) {
  async function send(method, url, data, params, signal) {
    try {
      const result = await axios.request({
        baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
        method,
        url,
        data,
        params,
        signal,
        timeout: method === 'get' || url.startsWith('/auth/') ? 75000 : 30000,
        headers: session
          ? { Authorization: 'Bearer ' + session.accessToken }
          : {},
        // Preserve decimal tokens before JS rounds large monetary values.
        transformResponse: [
          (raw) =>
            typeof raw === 'string' && raw
              ? JSON.parse(raw, (key, value, context) =>
                  typeof value === 'number' &&
                  ['ticketPrice', 'totalPrice', 'id', 'eventId'].includes(key)
                    ? (context?.source ?? String(value))
                    : value,
                )
              : raw,
        ],
      })
      return result.data
    } catch (error) {
      const status = error.response?.status
      if (status === 401 && session) expire()
      const detail = error.response?.data?.detail
      const safe =
        [400, 401, 403, 404, 409].includes(status) &&
        typeof detail === 'string' &&
        /^[\p{L}0-9 ,.'!?-]{1,180}$/u.test(detail) &&
        !/exception|stacktrace|sql|hibernate|constraint|jdbc|password hash/i.test(
          detail,
        )
      const messages = {
        400: 'Check your entries and try again.',
        401: 'Invalid email or password.',
        403: 'You do not have permission.',
        404: 'This item is no longer available.',
        409: 'This item has changed. Please try again.',
      }
      throw Object.assign(
        new Error(
          safe
            ? detail
            : messages[status] || connectionMessage(method, url),
        ),
        { status },
      )
    }
  }
  return {
    register: (data) => send('post', '/auth/register', data),
    login: (data) => send('post', '/auth/login', data),
    events: (params, signal) =>
      send(
        'get',
        Object.keys(params).length ? '/events/search' : '/events',
        undefined,
        params,
        signal,
      ),
    create: (data) => send('post', '/events', data),
    edit: (id, data) => send('put', '/events/' + id, data),
    remove: (id) => send('delete', '/events/' + id),
    add: (id, seats) => send('post', '/events/' + id + '/add-seats', { seats }),
    book: (id, tickets) => send('post', '/events/' + id + '/book', { tickets }),
    history: (signal) =>
      send('get', '/bookings/me', undefined, undefined, signal),
    cancel: (id) => send('post', '/bookings/' + id + '/cancel'),
  }
}
