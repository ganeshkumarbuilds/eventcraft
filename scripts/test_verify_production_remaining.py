"""Offline contract checks for remaining production verification."""
import json
import sys
import unittest
from datetime import datetime, timedelta, timezone
from decimal import Decimal
from pathlib import Path
from unittest.mock import patch
from urllib.parse import parse_qs, urlsplit

sys.path.insert(0, str(Path(__file__).resolve().parent))


class FakeEventCraftApi:
    """Small in-memory implementation of the documented controller contracts."""
    def __init__(self):
        self.events = []
        self.bookings = []
        self.calls = []
        self.next_event_id = 100
        self.next_booking_id = 500
        self.tokens = {'admin-token': 'ADMIN', 'owner-token': 'USER', 'other-token': 'USER'}
        self.credentials = {}

    def __call__(self, path, body=None, token=None, method=None):
        method = method or ('GET' if body is None else 'POST')
        self.calls.append((method, path, body, token))

        if path == '/events' and method == 'GET' and token is None:
            from verify_production_remaining import ApiHttpError
            raise ApiHttpError(401, 'Authentication is required.')

        if path == '/auth/login' and method == 'POST':
            if body['email'] == 'admin@example.invalid':
                return {'accessToken': 'admin-token', 'user': {'role': 'ADMIN'}}
            if body['email'] in self.credentials:
                token_value, role = self.credentials[body['email']]
                return {'accessToken': token_value, 'user': {'role': role}}
            raise AssertionError('unexpected login')

        if path == '/auth/register' and method == 'POST':
            token_value = 'owner-token' if 'owner' in body['email'] else 'other-token'
            self.credentials[body['email']] = (token_value, 'USER')
            return {'id': len(self.credentials), 'name': body['name'],
                    'email': body['email'], 'role': 'USER'}

        if path == '/events' and method == 'GET':
            self.require_role(token, {'USER', 'ADMIN'})
            return [dict(event) for event in self.events if not event.get('deleted')]

        if path == '/events' and method == 'POST':
            self.require_role(token, {'ADMIN'})
            event = dict(body)
            event['id'] = self.next_event_id
            self.next_event_id += 1
            self.events.append(event)
            return dict(event)

        if path.startswith('/events/search?') and method == 'GET':
            self.require_role(token, {'USER', 'ADMIN'})
            params = {key: values[-1] for key, values in parse_qs(urlsplit(path).query).items()}
            rows = [dict(event) for event in self.events if not event.get('deleted')]
            if params.get('name'):
                rows = [row for row in rows if params['name'].lower() in row['name'].lower()]
            if params.get('venue'):
                rows = [row for row in rows if params['venue'].lower() in row['venue'].lower()]
            if params.get('category'):
                rows = [row for row in rows if params['category'].lower() == row['category'].lower()]
            for key, operator in (('minPrice', lambda value, bound: value >= bound),
                                  ('maxPrice', lambda value, bound: value <= bound)):
                if key in params:
                    rows = [row for row in rows if operator(
                        Decimal(str(row['ticketPrice'])), Decimal(params[key]))]
            for key, operator in (('startDate', lambda value, bound: value >= bound),
                                  ('endDate', lambda value, bound: value <= bound)):
                if key in params:
                    bound = datetime.fromisoformat(params[key].replace('Z', '+00:00'))
                    rows = [row for row in rows if operator(
                        datetime.fromisoformat(row['dateTime'].replace('Z', '+00:00')), bound)]
            return rows

        if path.startswith('/events/') and path.endswith('/add-seats') and method == 'POST':
            self.require_role(token, {'ADMIN'})
            event = self.event_by_id(path.split('/')[2])
            event['seatsAvailable'] += body['seats']
            return dict(event)

        if path.startswith('/events/') and path.count('/') == 2:
            event = self.event_by_id(path.rsplit('/', 1)[1])
            if method == 'PUT':
                self.require_role(token, {'ADMIN'})
                event.update(body)
                return dict(event)
            if method == 'DELETE':
                self.require_role(token, {'ADMIN'})
                if any(str(row['eventId']) == str(event['id']) for row in self.bookings):
                    from verify_production_remaining import ApiHttpError
                    raise ApiHttpError(409, 'Event has booking history.')
                event['deleted'] = True
                return None

        if path.startswith('/events/') and path.endswith('/book') and method == 'POST':
            self.require_role(token, {'USER', 'ADMIN'})
            event = self.event_by_id(path.split('/')[2])
            tickets = body['tickets']
            event['seatsAvailable'] -= tickets
            booking = {
                'id': self.next_booking_id,
                'eventId': event['id'],
                'eventCode': event['eventCode'],
                'eventName': event['name'],
                'venue': event['venue'],
                'category': event['category'],
                'eventDateTime': event['dateTime'],
                'tickets': tickets,
                'totalPrice': str(Decimal(str(event['ticketPrice'])) * tickets),
                'status': 'CONFIRMED',
                'owner': token,
            }
            self.next_booking_id += 1
            self.bookings.append(booking)
            return dict(booking)

        if path == '/bookings/me' and method == 'GET':
            self.require_role(token, {'USER', 'ADMIN'})
            return [dict(row) for row in self.bookings if row['owner'] == token]

        if path.startswith('/bookings/') and path.endswith('/cancel') and method == 'POST':
            self.require_role(token, {'USER', 'ADMIN'})
            booking = next(row for row in self.bookings
                           if str(row['id']) == path.split('/')[2])
            if booking['owner'] != token:
                from verify_production_remaining import ApiHttpError
                raise ApiHttpError(403, 'Only the booking owner can cancel.')
            if booking['status'] != 'CONFIRMED':
                from verify_production_remaining import ApiHttpError
                raise ApiHttpError(409, 'Booking already cancelled.')
            event = self.event_by_id(booking['eventId'])
            event['seatsAvailable'] += booking['tickets']
            booking['status'] = 'CANCELLED'
            return dict(booking)

        raise AssertionError(f'Unsupported API contract: {method} {path}')

    def require_role(self, token, allowed):
        from verify_production_remaining import ApiHttpError
        role = self.tokens.get(token)
        if role not in allowed:
            raise ApiHttpError(403 if role else 401, 'Access denied.')

    def event_by_id(self, event_id):
        return next(event for event in self.events
                    if str(event['id']) == str(event_id) and not event.get('deleted'))


class RemainingProductionVerification(unittest.TestCase):
    def test_warmup_accepts_protected_events_401_without_writes(self):
        from verify_production_remaining import ApiHttpError, warm_up
        calls = []

        def api(path, body=None, token=None, method=None):
            calls.append((path, body, token, method))
            raise ApiHttpError(401, 'Authentication is required.')

        self.assertTrue(warm_up(api, lambda message: None))
        self.assertEqual(calls, [('/events', None, None, 'GET')])

    def test_write_timeout_reconciles_without_replaying(self):
        from verify_production_remaining import write_once
        calls = []

        def api(path, body=None, token=None, method=None):
            calls.append((path, body, token, method))
            raise TimeoutError('read timed out')

        recovered = write_once(
            api, '/events', {'eventCode': 'QA-UNIQUE-1'}, 'admin-token', 'POST',
            lambda: {'id': 42, 'eventCode': 'QA-UNIQUE-1'},
            'creating QA event', lambda message: None)
        self.assertEqual(recovered['id'], 42)
        self.assertEqual(len(calls), 1)

    def test_write_timeout_without_reconciliation_reports_uncertain(self):
        from verify_production_remaining import UncertainWrite, write_once
        calls = []

        def api(path, body=None, token=None, method=None):
            calls.append(path)
            raise TimeoutError('read timed out')

        with self.assertRaisesRegex(UncertainWrite, 'not retried') as caught:
            write_once(api, '/events', {}, 'admin-token', 'POST', lambda: None,
                       'creating QA event', lambda message: None)
        self.assertEqual(calls, ['/events'])
        self.assertEqual((caught.exception.method, caught.exception.path), ('POST', '/events'))

    def test_cleanup_does_not_repeat_uncertain_cancellation_or_delete(self):
        from verify_production_remaining import cleanup
        calls = []

        def api(path, body=None, token=None, method=None):
            method = method or ('GET' if body is None else 'POST')
            calls.append((method, path))
            if path == '/events':
                return [
                    {'id': 100, 'eventCode': 'QA-CRUD-100'},
                    {'id': 101, 'eventCode': 'QA-BOOK-101'},
                ]
            if path == '/bookings/me':
                return [{'id': 500, 'status': 'CONFIRMED'}]
            raise AssertionError(f'Cleanup unexpectedly wrote: {method} {path}')

        report = cleanup(
            api,
            'admin-token',
            crud_event_id=100,
            booking_event_id=101,
            booking_id=500,
            owner_token='owner-token',
            booking_attempted=True,
            skip_writes={
                ('DELETE', '/events/100'),
                ('POST', '/bookings/500/cancel'),
            },
            progress=lambda message: None,
        )
        self.assertTrue(report['bookingEventPreservedForHistory'])
        self.assertFalse(any(method in {'POST', 'DELETE'} for method, _path in calls))
        self.assertEqual(len(report['errors']), 2)

    def test_registration_timeout_reconciles_with_login_without_reposting(self):
        from verify_production_remaining import register
        calls = []

        def api(path, body=None, token=None, method=None):
            calls.append((path, method))
            if path == '/auth/register':
                raise TimeoutError('read timed out')
            return {'accessToken': 'owner-token', 'user': {'role': 'USER'}}

        login = register(api, 'owner', lambda message: None)
        self.assertEqual(login['accessToken'], 'owner-token')
        self.assertEqual([path for path, _method in calls], ['/auth/register', '/auth/login'])

    def test_production_uses_180_second_timeout(self):
        from verify_production_remaining import production

        class FakeResponse:
            status = 200
            def read(self):
                return b'[]'

        instances = []
        class FakeConnection:
            def __init__(self, host, timeout):
                self.host = host
                self.timeout = timeout
                self.request_args = None
                instances.append(self)
            def request(self, *args):
                self.request_args = args
            def getresponse(self):
                return FakeResponse()
            def close(self):
                pass

        with patch('verify_production_remaining.HTTPSConnection', FakeConnection):
            self.assertEqual(production('/events', method='GET'), [])
            self.assertEqual(instances[0].timeout, 180)

    def test_event_retrieval_uses_collection_endpoint(self):
        from verify_production_remaining import get_event
        calls = []
        event = {'id': 22, 'eventCode': 'QA-TEMP-22'}

        def api(path, body=None, token=None, method=None):
            calls.append((path, method))
            return [event]

        self.assertEqual(get_event(api, 22, 'admin-token'), event)
        self.assertEqual(calls, [('/events', 'GET')])

    def test_money_comparison_uses_decimal_semantics(self):
        from verify_production_remaining import values_equal
        self.assertTrue(values_equal('149.5', '149.50', 'ticketPrice'))

    def test_full_verification_matches_backend_routes_and_separates_event_lifecycles(self):
        from verify_production_remaining import DEMO_CODES, verify
        fake = FakeEventCraftApi()
        start = datetime.now(timezone.utc)
        for index, code in enumerate(DEMO_CODES):
            fake.events.append({
                'id': index + 1,
                'eventCode': code,
                'name': '[Demo] ' + code,
                'venue': 'Demo Venue',
                'category': 'Concert',
                'dateTime': (start + timedelta(days=40 + index)).isoformat().replace('+00:00', 'Z'),
                'ticketPrice': '750.00',
                'seatsAvailable': 10,
            })

        result = verify(fake, progress=lambda message: None)
        self.assertEqual(result['demonstrationCodesBefore'], DEMO_CODES)
        self.assertEqual(result['demonstrationCodesAfter'], DEMO_CODES)
        self.assertEqual(result['booking']['status'], 'CANCELLED')
        self.assertEqual(result['booking']['seatsAfterBooking'], 4)
        self.assertEqual(result['booking']['seatsAfterCancellation'], 5)

        deleted_ids = {
            int(call[1].split('/')[2]) for call in fake.calls
            if call[0] == 'DELETE' and call[1].startswith('/events/')
        }
        booking_event = next(event for event in fake.events
                             if event['eventCode'] == result['bookingEventCode'])
        self.assertNotIn(booking_event['id'], deleted_ids)
        self.assertTrue(booking_event.get('deleted') is not True)
        self.assertTrue(any(event.get('deleted') for event in fake.events
                            if event['eventCode'] == result['crudEventCode']))

        for method, path, _body, _token in fake.calls:
            segments = path.split('/')
            self.assertFalse(method == 'GET' and len(segments) == 3
                             and segments[1] == 'events' and segments[2].isdigit(),
                             path)
        self.assertTrue(any(method == 'PUT' and path.startswith('/events/')
                            for method, path, _body, _token in fake.calls))
        self.assertTrue(any(method == 'DELETE' and path.startswith('/events/')
                            for method, path, _body, _token in fake.calls))

    def test_search_rejects_wrong_minimum_price_row(self):
        from verify_production_remaining import VerificationFailure, assert_search_rows
        wrong = [{'id': 9001, 'ticketPrice': '100.00', 'dateTime': '2027-01-17T12:30:00Z'}]
        with self.assertRaises(VerificationFailure):
            assert_search_rows('minPrice', wrong, 9001, {'minPrice': '149.50'})


if __name__ == '__main__':
    unittest.main()
