"""Credential-gated verification of remaining EventCraft production behavior."""
import argparse
import getpass
import json
import os
import secrets
import sys
import uuid
import warnings
from decimal import Decimal
from datetime import datetime, timedelta, timezone
from http.client import HTTPSConnection
from urllib.parse import urlencode

HOST = 'eventcraft-backend-n0hq.onrender.com'
ADMIN_EMAIL_ENV = 'EVENTCRAFT_VERIFY_ADMIN_EMAIL'
ADMIN_PASSWORD_ENV = 'EVENTCRAFT_VERIFY_ADMIN_PASSWORD'


class ApiHttpError(RuntimeError):
    def __init__(self, status, detail):
        super().__init__(f'HTTP {status}: {detail}')
        self.status = status
        self.detail = detail


def production(path, body=None, token=None, method=None):
    connection = HTTPSConnection(HOST, timeout=90)
    if method is None:
        method = 'GET' if body is None else 'POST'
    headers = {'Accept': 'application/json'}
    if body is not None:
        headers['Content-Type'] = 'application/json'
    if token:
        headers['Authorization'] = 'Bearer ' + token
    try:
        connection.request(method, '/api' + path,
                           None if body is None else json.dumps(body), headers)
        response = connection.getresponse()
        raw = response.read()
        if not raw:
            payload = None
        else:
            try:
                payload = json.loads(raw)
            except json.JSONDecodeError:
                payload = {'detail': raw.decode('utf-8', 'replace')}
        if response.status not in (200, 201, 204):
            detail = payload.get('detail') if isinstance(payload, dict) else str(payload)
            raise ApiHttpError(response.status, detail or 'Request failed')
        return payload
    finally:
        connection.close()


def expected_status(api, path, body, token, allowed, method=None):
    try:
        api(path, body, token, method)
        if 200 not in allowed:
            raise RuntimeError(f'Expected one of HTTP {sorted(allowed)} at {path}, but request succeeded')
        return 200
    except ApiHttpError as error:
        if error.status not in allowed:
            raise
        return error.status


def cleanup(api, admin_token, temp_event_id=None, booking_id=None, owner_token=None):
    report = {
        'bookingCancelled': False,
        'temporaryEventDeleted': False,
        'errors': [],
    }
    if booking_id is not None:
        try:
            response = api('/bookings/' + str(booking_id) + '/cancel', None,
                           owner_token or admin_token, 'POST')
            report['bookingCancelled'] = (
                isinstance(response, dict) and response.get('status') == 'CANCELLED'
            )
        except ApiHttpError as error:
            report['errors'].append('booking cleanup: HTTP ' + str(error.status))
        except Exception as error:
            report['errors'].append('booking cleanup: ' + str(error))
    if temp_event_id is not None:
        try:
            api('/events/' + str(temp_event_id), None, admin_token, 'DELETE')
            report['temporaryEventDeleted'] = True
        except ApiHttpError as error:
            report['errors'].append('event cleanup: HTTP ' + str(error.status))
        except Exception as error:
            report['errors'].append('event cleanup: ' + str(error))
    return report


class VerificationFailure(RuntimeError):
    def __init__(self, message, cleanup_report=None):
        super().__init__(message)
        self.cleanup_report = cleanup_report or {}


def assert_search_rows(label, rows, temp_event_id, params):
    if not isinstance(rows, list):
        raise VerificationFailure('Search ' + label + ' did not return a list')
    if not any(row.get('id') == temp_event_id for row in rows):
        raise VerificationFailure('Search ' + label + ' did not return the temporary event')
    for row in rows:
        if 'name' in params and params['name'].lower() not in str(row.get('name', '')).lower():
            raise VerificationFailure('Name filter returned a wrong row')
        if 'venue' in params and params['venue'].lower() not in str(row.get('venue', '')).lower():
            raise VerificationFailure('Venue filter returned a wrong row')
        if 'category' in params and params['category'].lower() != str(row.get('category', '')).lower():
            raise VerificationFailure('Category filter returned a wrong row')
        if 'minPrice' in params and Decimal(str(row.get('ticketPrice'))) < Decimal(params['minPrice']):
            raise VerificationFailure('Minimum-price filter returned a wrong row')
        if 'maxPrice' in params and Decimal(str(row.get('ticketPrice'))) > Decimal(params['maxPrice']):
            raise VerificationFailure('Maximum-price filter returned a wrong row')
        row_time = datetime.fromisoformat(str(row.get('dateTime', '')).replace('Z', '+00:00'))
        if 'startDate' in params:
            start = datetime.fromisoformat(params['startDate'].replace('Z', '+00:00'))
            if row_time < start:
                raise VerificationFailure('Start-date filter returned a wrong row')
        if 'endDate' in params:
            end = datetime.fromisoformat(params['endDate'].replace('Z', '+00:00'))
            if row_time > end:
                raise VerificationFailure('End-date filter returned a wrong row')


def register(api, label):
    suffix = uuid.uuid4().hex
    email = f'eventcraft-{label}-{suffix}@example.invalid'
    password = 'Verification!' + secrets.token_urlsafe(18)
    api('/auth/register', {'name': f'EventCraft {label}', 'email': email, 'password': password})
    login = api('/auth/login', {'email': email, 'password': password})
    return login


def verify(api, admin_email='admin@example.invalid', admin_password='secret'):
    temp_event_id = None
    booking_id = None
    owner_token = None
    admin_token = None
    temp_deleted = False
    cleanup_report = {'bookingCancelled': False, 'temporaryEventDeleted': False, 'errors': []}
    try:
        login = api('/auth/login', {'email': admin_email, 'password': admin_password})
        if login.get('user', {}).get('role') != 'ADMIN' or not login.get('accessToken'):
            raise PermissionError('Administrator authentication required')
        admin_token = login['accessToken']

        before = api('/events', token=admin_token)
        demo_codes_before = sorted({
            row['eventCode'] for row in before
            if str(row.get('eventCode', '')).upper().startswith('DEMO-')
        })
        expected_demo_codes = sorted([
            'DEMO-HYD', 'DEMO-TECH', 'DEMO-BAT', 'DEMO-LAUGH', 'DEMO-WEB',
            'DEMO-ART', 'DEMO-RAGA', 'DEMO-MEET', 'DEMO-AI', 'DEMO-GOAL',
            'DEMO-DANCE', 'DEMO-LENS', 'DEMO-INDIE', 'DEMO-BIZ', 'DEMO-TALES',
            'DEMO-DUSK',
        ])
        missing = sorted(set(expected_demo_codes) - set(demo_codes_before))
        if missing:
            raise VerificationFailure('Demonstration catalogue missing: ' + ', '.join(missing))

        suffix = uuid.uuid4().hex[:8].upper()
        temporary_code = f'QA-TEMP-{suffix}'
        created_at = datetime.now(timezone.utc)
        date_time = (created_at + timedelta(days=30)).replace(microsecond=0).isoformat().replace('+00:00', 'Z')
        created = api('/events', {
            'eventCode': temporary_code,
            'name': '[QA] Temporary Verification Event',
            'venue': 'QA Venue, Test City',
            'category': 'Workshop',
            'dateTime': date_time,
            'ticketPrice': '123.45',
            'seatsAvailable': 5,
        }, admin_token)
        temp_event_id = created['id']

        created_expected = {
            'eventCode': temporary_code,
            'name': '[QA] Temporary Verification Event',
            'venue': 'QA Venue, Test City',
            'category': 'Workshop',
            'ticketPrice': '123.45',
            'seatsAvailable': 5,
        }
        for key, value in created_expected.items():
            if str(created.get(key)) != str(value):
                raise VerificationFailure('Created event field mismatch: ' + key)

        persisted_created = next((row for row in api('/events', token=admin_token)
                                  if row.get('id') == temp_event_id), None)
        if persisted_created is None:
            raise VerificationFailure('Created temporary event was not retrievable')
        for key, value in created_expected.items():
            if str(persisted_created.get(key)) != str(value):
                raise VerificationFailure('Persisted created-event field mismatch: ' + key)

        updated = api('/events/' + str(temp_event_id), {
            'eventCode': temporary_code,
            'name': '[QA] Updated Temporary Verification Event',
            'venue': 'QA Updated Venue, Test City',
            'category': 'Conference',
            'dateTime': date_time,
            'ticketPrice': '149.50',
        }, admin_token, 'PUT')
        updated_expected = {
            'eventCode': temporary_code,
            'name': '[QA] Updated Temporary Verification Event',
            'venue': 'QA Updated Venue, Test City',
            'category': 'Conference',
            'ticketPrice': '149.50',
        }
        for key, value in updated_expected.items():
            if str(updated.get(key)) != str(value):
                raise VerificationFailure('Updated event response field mismatch: ' + key)

        persisted_updated = next((row for row in api('/events', token=admin_token)
                                  if row.get('id') == temp_event_id), None)
        if persisted_updated is None:
            raise VerificationFailure('Updated temporary event was not retrievable')
        for key, value in updated_expected.items():
            if str(persisted_updated.get(key)) != str(value):
                raise VerificationFailure('Persisted updated-event field mismatch: ' + key)

        seats_added = api('/events/' + str(temp_event_id) + '/add-seats',
                          {'seats': 3}, admin_token)
        if seats_added.get('seatsAvailable') != 8:
            raise VerificationFailure('Seat-addition response did not report 8 seats')
        persisted_seats = next((row for row in api('/events', token=admin_token)
                                if row.get('id') == temp_event_id), None)
        if persisted_seats is None or persisted_seats.get('seatsAvailable') != 8:
            raise VerificationFailure('Persisted temporary event did not have 8 seats')

        owner_login = register(api, 'owner')
        other_login = register(api, 'other')
        owner_token = owner_login['accessToken']
        other_token = other_login['accessToken']

        ordinary_create = expected_status(api, '/events', {
            'eventCode': f'QA-FORBIDDEN-{suffix}',
            'name': '[QA] Forbidden Event',
            'venue': 'Forbidden Venue',
            'category': 'Workshop',
            'dateTime': date_time,
            'ticketPrice': '1.00',
            'seatsAvailable': 1,
        }, owner_token, {403})
        ordinary_update = expected_status(api, '/events/' + str(temp_event_id), {
            'eventCode': temporary_code,
            'name': '[QA] Unauthorized Change',
            'venue': 'Forbidden Venue',
            'category': 'Workshop',
            'dateTime': date_time,
            'ticketPrice': '1.00',
        }, owner_token, {403}, 'PUT')
        ordinary_delete = expected_status(api, '/events/' + str(temp_event_id), None,
                                          owner_token, {403}, 'DELETE')
        ordinary_add_seats = expected_status(api, '/events/' + str(temp_event_id) + '/add-seats',
                                             {'seats': 1}, owner_token, {403})

        booking = api('/events/' + str(temp_event_id) + '/book', {'tickets': 1}, owner_token)
        booking_id = booking['id']
        seats_after_booking = api('/events/' + str(temp_event_id),
                                 token=admin_token).get('seatsAvailable')
        if seats_after_booking != persisted_seats['seatsAvailable'] - 1:
            raise VerificationFailure('Booking did not reduce temporary-event inventory by exactly one')
        cross_account_cancel = expected_status(
            api, '/bookings/' + str(booking_id) + '/cancel',
            None, other_token, {403, 404}, 'POST')

        cancelled = api('/bookings/' + str(booking_id) + '/cancel',
                        None, owner_token, 'POST')
        if cancelled.get('status') != 'CANCELLED':
            raise VerificationFailure('Cancellation response did not report CANCELLED')

        history = api('/bookings/me', token=owner_token)
        history_row = next((row for row in history if row.get('id') == booking_id), None)
        if history_row is None or history_row.get('status') != 'CANCELLED':
            raise VerificationFailure('Cancelled booking was not persisted in booking history')

        seats_before_booking = persisted_seats['seatsAvailable']
        seats_after_cancel = api('/events/' + str(temp_event_id), token=admin_token).get('seatsAvailable')
        if seats_after_cancel != seats_before_booking:
            raise VerificationFailure('Cancellation did not restore temporary-event inventory exactly')

        duplicate_cancel = expected_status(
            api, '/bookings/' + str(booking_id) + '/cancel',
            None, owner_token, {409}, 'POST')

        def search(params):
            path = '/events/search?' + urlencode(params)
            return api(path, token=owner_token)

        searches = {}
        searches['name'] = search({'name': 'Updated Temporary Verification'})
        searches['venue'] = search({'venue': 'QA Updated'})
        searches['category'] = search({'category': 'Conference'})
        searches['startDate'] = search({
            'startDate': (created_at - timedelta(days=1)).isoformat().replace('+00:00', 'Z')
        })
        searches['endDate'] = search({
            'endDate': (created_at + timedelta(days=31)).isoformat().replace('+00:00', 'Z')
        })
        searches['minPrice'] = search({'minPrice': '149.50'})
        searches['maxPrice'] = search({'maxPrice': '149.50'})
        searches['combined'] = search({
            'name': 'Updated Temporary Verification',
            'venue': 'QA Updated',
            'category': 'Conference',
            'startDate': (created_at - timedelta(days=1)).isoformat().replace('+00:00', 'Z'),
            'endDate': (created_at + timedelta(days=31)).isoformat().replace('+00:00', 'Z'),
            'minPrice': '149.50',
            'maxPrice': '149.50',
        })

        filter_params = {
            'name': {'name': 'Updated Temporary Verification'},
            'venue': {'venue': 'QA Updated'},
            'category': {'category': 'Conference'},
            'startDate': {'startDate': (created_at - timedelta(days=1)).isoformat().replace('+00:00', 'Z')},
            'endDate': {'endDate': (created_at + timedelta(days=31)).isoformat().replace('+00:00', 'Z')},
            'minPrice': {'minPrice': '149.50'},
            'maxPrice': {'maxPrice': '149.50'},
            'combined': {
                'name': 'Updated Temporary Verification',
                'venue': 'QA Updated',
                'category': 'Conference',
                'startDate': (created_at - timedelta(days=1)).isoformat().replace('+00:00', 'Z'),
                'endDate': (created_at + timedelta(days=31)).isoformat().replace('+00:00', 'Z'),
                'minPrice': '149.50',
                'maxPrice': '149.50',
            },
        }
        for label, rows in searches.items():
            assert_search_rows(label, rows, temp_event_id, filter_params[label])

        api('/events/' + str(temp_event_id), None, admin_token, 'DELETE')
        temp_deleted = True
        remaining = api('/events', token=admin_token)
        if any(row.get('id') == temp_event_id for row in remaining):
            raise VerificationFailure('Temporary event remained retrievable after deletion')
        remaining_search = search({'name': 'Updated Temporary Verification'})
        if any(row.get('id') == temp_event_id for row in remaining_search):
            raise VerificationFailure('Temporary event remained in search after deletion')

        after = api('/events', token=admin_token)
        demo_codes_after = sorted({
            row['eventCode'] for row in after
            if str(row.get('eventCode', '')).upper().startswith('DEMO-')
        })
        if demo_codes_after != demo_codes_before:
            raise VerificationFailure(
                'Demonstration catalogue changed: before=' +
                ','.join(demo_codes_before) + ' after=' + ','.join(demo_codes_after))

        return {
            'administratorRole': login['user']['role'],
            'temporaryEventCode': temporary_code,
            'temporaryEventCreated': True,
            'temporaryEventCreatedValues': created_expected,
            'temporaryEventUpdated': True,
            'temporaryEventUpdatedValues': updated_expected,
            'temporarySeatsAdded': True,
            'temporarySeatsAddedValue': 8,
            'temporaryEventDeleted': True,
            'ordinaryCreateStatus': ordinary_create,
            'ordinaryUpdateStatus': ordinary_update,
            'ordinaryDeleteStatus': ordinary_delete,
            'ordinaryAddSeatsStatus': ordinary_add_seats,
            'crossAccountCancelStatus': cross_account_cancel,
            'cancellation': {
                'status': cancelled.get('status'),
                'persistedStatus': history_row.get('status'),
                'restoredSeats': seats_after_cancel - seats_after_booking,
                'seatsBefore': seats_before_booking,
                'seatsAfterBooking': seats_after_booking,
                'seatsAfterCancellation': seats_after_cancel,
            },
            'duplicateCancelStatus': duplicate_cancel,
            'searches': {label: [row.get('id') for row in rows]
                         for label, rows in searches.items()},
            'demonstrationCodesBefore': demo_codes_before,
            'demonstrationCodesAfter': demo_codes_after,
        }
    except PermissionError:
        raise
    except VerificationFailure as error:
        cleanup_report = cleanup(
            api, admin_token, temp_event_id,
            booking_id if not temp_deleted else None,
            owner_token)
        raise VerificationFailure(str(error), cleanup_report)
    except Exception as error:
        cleanup_report = cleanup(
            api, admin_token, temp_event_id,
            booking_id, owner_token)
        raise VerificationFailure(str(error), cleanup_report)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--production', action='store_true', required=True)
    args = parser.parse_args()
    warnings.simplefilter('error', getpass.GetPassWarning)
    try:
        email = os.getenv(ADMIN_EMAIL_ENV) or getpass.getpass('Administrator email (hidden): ')
        password = os.getenv(ADMIN_PASSWORD_ENV) or getpass.getpass('Administrator password: ')
        if not email.strip() or not password:
            sys.exit('Administrator email and password are required.')
        result = verify(
            lambda path, body=None, token=None, method=None:
                production(path, body, token, method),
            email.strip(),
            password,
        )
        print(json.dumps(result, indent=2))
    except PermissionError as error:
        sys.exit(str(error))
    except VerificationFailure as error:
        report = {
            'status': 'FAILED',
            'error': str(error),
            'cleanup': error.cleanup_report,
        }
        print(json.dumps(report, indent=2), file=sys.stderr)
        sys.exit(1)
    except ApiHttpError as error:
        print(json.dumps({'status': 'FAILED', 'error': str(error),
                          'cleanup': {'bookingCancelled': False,
                                      'temporaryEventDeleted': False,
                                      'errors': ['Use the private rerun command; verify partial cleanup manually.']}},
                         indent=2), file=sys.stderr)
        sys.exit(1)
    except (EOFError, OSError, KeyError, TypeError, ValueError, getpass.GetPassWarning) as error:
        sys.exit(f'Stopped: {error}')


if __name__ == '__main__':
    main()
