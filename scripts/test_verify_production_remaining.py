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
                return [{
                    'id': 9000,
                    'eventCode': 'DEMO-HYD',
                    'name': '[Demo] Hyderabad Music Festival',
                    'venue': 'Lakefront Arena, Hyderabad',
                    'category': 'Concert',
                    'dateTime': '2027-01-17T12:30:00Z',
                    'ticketPrice': '750.00',
                    'seatsAvailable': 120,
                }] if body is None else {
                    'id': 9001,
                    'eventCode': body['eventCode'],
                    'name': body['name'],
                    'venue': body['venue'],
                    'category': body['category'],
                    'dateTime': body['dateTime'],
                    'ticketPrice': body['ticketPrice'],
                    'seatsAvailable': body['seatsAvailable'],
                }
            if path.startswith('/events/') and '/book' in path:
                return {'id': 9100}
            if path.startswith('/bookings/') and path.endswith('/cancel'):
                if token == 'other':
                    raise ApiHttpError(403, 'Forbidden')
                cancellationCount += 1
                if cancellationCount > 1:
                    raise ApiHttpError(409, 'Already cancelled')
                return {'id': 9100, 'status': 'CANCELLED'}
            if path.startswith('/events/search'):
                return [{'eventCode': 'DEMO-HYD'}]
            if path.startswith('/events/') and method == 'DELETE':
                if token != 'admin':
                    raise ApiHttpError(403, 'Forbidden')
                return None
            if path.startswith('/events/'):
                if token != 'admin':
                    raise ApiHttpError(403, 'Forbidden')
                if '/add-seats' in path:
                    return {'id': 9000, 'seatsAvailable': 123}
                return {'id': 9000}
            raise AssertionError(path)

        result = verify(api)
        self.assertEqual(result['demonstrationCodesBefore'], ['DEMO-HYD'])
        self.assertEqual(result['demonstrationCodesAfter'], ['DEMO-HYD'])
        self.assertNotEqual(result['temporaryEventCode'], 'DEMO-HYD')


if __name__ == '__main__':
    unittest.main()
