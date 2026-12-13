"""Offline provisioning checks. No network or environment credentials."""
import unittest
from datetime import datetime, timezone
from unittest.mock import Mock


class Demonstrations(unittest.TestCase):
    def test_catalogue(self):
        from demo import catalogue
        now = datetime.now(timezone.utc)
        events = catalogue(now)
        self.assertEqual(len(events), 16)
        self.assertEqual(len({e['eventCode'] for e in events}), 16)
        self.assertEqual({e['category'] for e in events}, set(
            'Concert Conference Sports Theatre Workshop Exhibition Festival Networking'.split()))
        for event in events:
            self.assertIn('[Demo]', event['name'])
            self.assertGreater((datetime.fromisoformat(event['dateTime']) - now).days, 28)
        seats = [e['seatsAvailable'] for e in events]
        self.assertIn(0, seats)
        self.assertTrue(any(0 < n < 5 for n in seats))
        self.assertTrue(any(e['ticketPrice'] == 0 for e in events))
        self.assertGreaterEqual(events[0]['seatsAvailable'], 2)

    def test_repeat_preserves_existing_inventory_and_metadata(self):
        from demo import provision
        records = []

        def api(path, body=None, token=None):
            if path == '/auth/login':
                return {'accessToken': 'mock', 'user': {'role': 'ADMIN'}}
            self.assertEqual(token, 'mock')
            self.assertEqual(path, '/events')
            if body is None:
                return records.copy()
            records.append(body)
            return body

        self.assertEqual(provision(api, {}), 16)
        records[0].update(name='Changed', seatsAvailable=1)
        records[1].update(eventCode='RENAMED')
        self.assertEqual(provision(api, {}), 0)
        self.assertEqual(len(records), 16)
        self.assertEqual(records[0]['seatsAvailable'], 1)

    def test_non_admin_stops_before_listing(self):
        from demo import provision
        api = Mock(return_value={'user': {'role': 'USER'}})
        with self.assertRaises(PermissionError):
            provision(api, {})
        api.assert_called_once_with('/auth/login', {})
