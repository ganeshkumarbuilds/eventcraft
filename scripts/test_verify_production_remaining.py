"""Offline checks for the credential-gated remaining-production verifier."""
import sys
import unittest
from unittest.mock import Mock
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))


class RemainingProductionVerification(unittest.TestCase):
    def test_requires_administrator_role_before_mutations(self):
        from verify_production_remaining import verify

        api = Mock(return_value={'accessToken': 'mock', 'user': {'role': 'USER'}})
        with self.assertRaises(PermissionError):
            verify(api)
        api.assert_called_once_with('/auth/login', {'email': 'admin@example.invalid', 'password': 'secret'})

    def test_catalogue_preserved_by_unique_codes(self):
        from verify_production_remaining import verify
        from verify_production_remaining import ApiHttpError

        calls = []
        cancellationCount = 0
        temp = {'id': 9001, 'eventCode': 'QA-TEMP-TEST', 'name': '[QA] Temporary Verification Event',
                'venue': 'QA Venue, Test City', 'category': 'Workshop',
                'dateTime': '2027-01-10T12:30:00Z', 'ticketPrice': '123.45', 'seatsAvailable': 5}
        temp_updated = dict(temp, name='[QA] Updated Temporary Verification Event',
                            venue='QA Updated Venue, Test City', category='Conference',
                            ticketPrice='149.50', seatsAvailable=8)
        demo = {'id': 9000, 'eventCode': 'DEMO-HYD',
                'name': '[Demo] Hyderabad Music Festival',
                'venue': 'Lakefront Arena, Hyderabad', 'category': 'Concert',
                'dateTime': '2027-01-17T12:30:00Z', 'ticketPrice': '750.00', 'seatsAvailable': 120}
        demo_codes = [
            'DEMO-HYD', 'DEMO-TECH', 'DEMO-BAT', 'DEMO-LAUGH', 'DEMO-WEB',
            'DEMO-ART', 'DEMO-RAGA', 'DEMO-MEET', 'DEMO-AI', 'DEMO-GOAL',
            'DEMO-DANCE', 'DEMO-LENS', 'DEMO-INDIE', 'DEMO-BIZ', 'DEMO-TALES',
            'DEMO-DUSK',
        ]
        demo_rows = [dict(demo, id=10000 + index, eventCode=code)
                     for index, code in enumerate(demo_codes)]
        inventory = {'value': 5}
        booking = {'id': 9100, 'status': 'CONFIRMED', 'eventId': temp['id'], 'tickets': 1, 'totalPrice': '149.50'}
        deleted = {'value': False}
        phase = {'created': False, 'updated': False}

        def api(path, body=None, token=None, method=None):
            nonlocal cancellationCount
            calls.append((path, body, token))
            if path == '/auth/login':
                email = body['email']
                if email == 'admin@example.invalid':
                    return {'accessToken': 'admin', 'user': {'role': 'ADMIN'}}
                if 'owner' in email:
                    return {'accessToken': 'owner', 'user': {'role': 'USER'}}
                return {'accessToken': 'other', 'user': {'role': 'USER'}}
            if path == '/auth/register':
                return {'id': len(calls), 'role': 'USER'}
            if path == '/events':
                if body is not None and token in {'owner', 'other'}:
                    raise ApiHttpError(403, 'Forbidden')
                if body is None:
                    if deleted['value']:
                        return demo_rows
                    if phase['updated']:
                        return demo_rows + [dict(temp_updated)]
                    if phase['created']:
                        return demo_rows + [temp]
                    return demo_rows
                created = dict(temp, eventCode=body['eventCode'])
                temp.update(created)
                phase['created'] = True
                return created
            if path.startswith('/events/') and '/book' in path:
                inventory['value'] -= 1
                temp_updated['seatsAvailable'] = 7
                return {'id': 9100}
            if path == '/bookings/me':
                booking['status'] = 'CANCELLED'
                return [booking]
            if path.startswith('/bookings/') and path.endswith('/cancel'):
                if token == 'other':
                    raise ApiHttpError(403, 'Forbidden')
                cancellationCount += 1
                if cancellationCount > 1:
                    raise ApiHttpError(409, 'Already cancelled')
                inventory['value'] += 1
                temp_updated['seatsAvailable'] = 8
                booking['status'] = 'CANCELLED'
                return booking
            if path.startswith('/events/search'):
                if deleted['value']:
                    return [demo]
                if 'Hyderabad' in path:
                    return [demo]
                if 'name=' in path:
                    return [temp_updated]
                return [temp_updated]
            if path.startswith('/events/') and method == 'DELETE':
                if token != 'admin':
                    raise ApiHttpError(403, 'Forbidden')
                deleted['value'] = True
                return None
            if path.startswith('/events/'):
                if token != 'admin':
                    raise ApiHttpError(403, 'Forbidden')
                if '/add-seats' in path:
                    temp_updated['seatsAvailable'] = 8
                    temp.update(temp_updated)
                    return temp_updated
                if method == 'PUT':
                    temp_updated['eventCode'] = body['eventCode']
                    temp.update(temp_updated)
                    phase['updated'] = True
                    return temp_updated
                return temp_updated
            raise AssertionError(path)

        result = verify(api)
        self.assertEqual(result['demonstrationCodesBefore'], sorted(demo_codes))
        self.assertEqual(result['demonstrationCodesAfter'], sorted(demo_codes))
        self.assertNotEqual(result['temporaryEventCode'], 'DEMO-HYD')
        self.assertTrue(result['temporaryEventDeleted'])
        self.assertEqual(result['cancellation']['status'], 'CANCELLED')
        self.assertEqual(result['cancellation']['restoredSeats'], 1)
        mutation_paths = [call[0] for call in calls if call[0] != '/events/search']
        self.assertFalse(any('/DEMO-' in path for path in mutation_paths))

    def test_cleanup_removes_only_temporary_event(self):
        from verify_production_remaining import cleanup

        calls = []
        def api(path, body=None, token=None, method=None):
            calls.append((path, method, token))
            if path.startswith('/bookings/') and path.endswith('/cancel'):
                return {'status': 'CANCELLED'}
            return None

        report = cleanup(api, 'admin', 9001, 9100)
        self.assertTrue(report['bookingCancelled'])
        self.assertTrue(report['temporaryEventDeleted'])
        self.assertFalse(any('DEMO-' in str(call) for call in calls))

    def test_search_rejects_wrong_minimum_price_row(self):
        from verify_production_remaining import assert_search_rows
        from verify_production_remaining import VerificationFailure

        wrong = [{
            'id': 9001,
            'ticketPrice': '100.00',
            'dateTime': '2027-01-17T12:30:00Z',
        }]
        with self.assertRaises(VerificationFailure):
            assert_search_rows(
                'minPrice',
                wrong,
                9001,
                {'minPrice': '149.50'},
            )


if __name__ == '__main__':
    unittest.main()
