"""Credential-gated verification of remaining EventCraft production behavior."""
import argparse
import getpass
import json
import os
import secrets
import socket
import sys
import uuid
import warnings
from datetime import datetime, timedelta, timezone
from decimal import Decimal
from http.client import HTTPSConnection
from urllib.parse import urlencode

HOST = 'eventcraft-backend-n0hq.onrender.com'
ADMIN_EMAIL_ENV = 'EVENTCRAFT_VERIFY_ADMIN_EMAIL'
ADMIN_PASSWORD_ENV = 'EVENTCRAFT_VERIFY_ADMIN_PASSWORD'
DEMO_CODES = sorted([
    'DEMO-HYD', 'DEMO-TECH', 'DEMO-BAT', 'DEMO-LAUGH', 'DEMO-WEB',
    'DEMO-ART', 'DEMO-RAGA', 'DEMO-MEET', 'DEMO-AI', 'DEMO-GOAL',
    'DEMO-DANCE', 'DEMO-LENS', 'DEMO-INDIE', 'DEMO-BIZ', 'DEMO-TALES',
    'DEMO-DUSK',
])


class ApiHttpError(RuntimeError):
    def __init__(self, status, detail):
        super().__init__(f'HTTP {status}: {detail}')
        self.status = status
        self.detail = detail


class VerificationFailure(RuntimeError):
    def __init__(self, message, cleanup_report=None):
        super().__init__(message)
        self.cleanup_report = cleanup_report or {}


class UncertainWrite(VerificationFailure):
    def __init__(self, path, method, message):
        super().__init__(message)
        self.path = path
        self.method = method


def report_step(message):
    print(f'[verification] {message}', flush=True)


def production(path, body=None, token=None, method=None):
    """Make exactly one HTTPS request; callers reconcile timed-out writes."""
    connection = HTTPSConnection(HOST, timeout=180)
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


def warm_up(api, progress=report_step):
    """Wake the backend using the protected, read-only event list."""
    progress('Warming backend with read-only GET /api/events')
    try:
        api('/events', method='GET')
    except ApiHttpError as error:
        if error.status == 401:
            return True
        raise
    raise VerificationFailure('Warm-up expected HTTP 401 from protected GET /api/events')


def values_equal(actual, expected, key=None):
    if key in {'ticketPrice', 'totalPrice'}:
        try:
            return Decimal(str(actual)) == Decimal(str(expected))
        except Exception:
            return False
    if key in {'id', 'eventId', 'seatsAvailable', 'tickets'}:
        try:
            return int(actual) == int(expected)
        except (TypeError, ValueError):
            return False
    return actual == expected


def assert_fields(actual, expected, label):
    if not isinstance(actual, dict):
        raise VerificationFailure(label + ' did not return an object')
    for key, value in expected.items():
        if not values_equal(actual.get(key), value, key):
            raise VerificationFailure(label + ' field mismatch: ' + key)


def get_event(api, event_id, token):
    """Find an event only via the supported GET /api/events collection route."""
    rows = api('/events', token=token, method='GET')
    return next((row for row in rows
                 if str(row.get('id')) == str(event_id)), None)


def get_event_by_code(api, event_code, token):
    rows = api('/events', token=token, method='GET')
    return next((row for row in rows
                 if row.get('eventCode') == event_code), None)


def get_booking(api, booking_id, token):
    rows = api('/bookings/me', token=token, method='GET')
    return next((row for row in rows
                 if str(row.get('id')) == str(booking_id)), None)


def write_once(api, path, body, token, method, reconcile, label,
               progress=report_step):
    """Send a write once; on timeout, use only a read-only reconciliation."""
    progress(label)
    try:
        return api(path, body, token, method)
    except (TimeoutError, socket.timeout) as error:
        progress(label + ' timed out; reconciling with a read-only request (no write retry)')
        try:
            result = reconcile()
        except Exception as reconcile_error:
            raise UncertainWrite(path, method,
                f'{label} timed out and read-only reconciliation failed: {reconcile_error}'
            ) from error
        if result is None:
            raise UncertainWrite(path, method,
                f'{label} timed out; outcome remains uncertain. The write was not retried.'
            ) from error
        return result


def write_status_once(api, path, body, token, method, allowed, reconcile,
                      label, progress=report_step):
    progress(label)
    try:
        result = api(path, body, token, method)
        return 200, result
    except ApiHttpError as error:
        if error.status not in allowed:
            raise
        return error.status, None
    except (TimeoutError, socket.timeout) as error:
        progress(label + ' timed out; reconciling with a read-only request (no write retry)')
        try:
            result = reconcile()
        except Exception as reconcile_error:
            raise UncertainWrite(
                path, method,
                f'{label} timed out and read-only reconciliation failed: {reconcile_error}'
            ) from error
        if result is None:
            raise UncertainWrite(path, method,
                f'{label} timed out; outcome remains uncertain. The write was not retried.'
            ) from error
        return 200, result


def assert_search_rows(label, rows, event_id, params):
    if not isinstance(rows, list):
        raise VerificationFailure('Search ' + label + ' did not return a list')
    if not any(str(row.get('id')) == str(event_id) for row in rows):
        raise VerificationFailure('Search ' + label + ' did not return the QA event')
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


def register(api, label, progress):
    suffix = uuid.uuid4().hex
    email = f'eventcraft-{label}-{suffix}@example.invalid'
    password = 'Verification!' + secrets.token_urlsafe(18)
    body = {'name': f'EventCraft {label}', 'email': email, 'password': password}
    progress('Registering disposable synthetic ' + label + ' account')
    try:
        api('/auth/register', body, method='POST')
    except (TimeoutError, socket.timeout) as error:
        progress('Registration timed out; reconciling with login only (registration will not be retried)')
        try:
            login = api('/auth/login', {'email': email, 'password': password}, method='POST')
        except Exception as reconcile_error:
            raise VerificationFailure(
                'Synthetic account registration timed out and could not be reconciled; '
                'registration was not retried.'
            ) from reconcile_error
        if not login.get('accessToken'):
            raise VerificationFailure(
                'Synthetic account registration timed out and login found no account; '
                'registration was not retried.'
            ) from error
        return login
    progress('Logging in disposable synthetic ' + label + ' account')
    return api('/auth/login', {'email': email, 'password': password}, method='POST')


def cleanup(api, admin_token, crud_event_id=None, booking_event_id=None,
            booking_id=None, owner_token=None, booking_attempted=False,
            extra_qa_event_ids=None, skip_writes=None, progress=report_step):
    skip_writes = skip_writes or set()
    report = {
        'bookingCancelled': False,
        'crudEventDeleted': False,
        'bookingEventDeleted': False,
        'bookingEventPreservedForHistory': False,
        'errors': [],
    }
    if booking_id is not None and owner_token:
        try:
            current = get_booking(api, booking_id, owner_token)
            if current and current.get('status') == 'CONFIRMED':
                cancel_path = '/bookings/' + str(booking_id) + '/cancel'
                if ('POST', cancel_path) in skip_writes:
                    report['errors'].append('booking cleanup skipped to avoid retrying an uncertain cancellation')
                else:
                    response = write_once(
                        api, cancel_path, None, owner_token, 'POST',
                        lambda: (lambda row: row if row and row.get('status') == 'CANCELLED' else None)(
                            get_booking(api, booking_id, owner_token)),
                        'Cleaning up active QA booking', progress)
                    report['bookingCancelled'] = bool(
                        isinstance(response, dict) and response.get('status') == 'CANCELLED')
            elif current and current.get('status') == 'CANCELLED':
                report['bookingCancelled'] = True
        except Exception as error:
            report['errors'].append('booking cleanup: ' + str(error))

    if crud_event_id is not None and admin_token:
        try:
            event = get_event(api, crud_event_id, admin_token)
            if event:
                delete_path = '/events/' + str(crud_event_id)
                if ('DELETE', delete_path) in skip_writes:
                    report['errors'].append('CRUD event cleanup skipped to avoid retrying an uncertain deletion')
                else:
                    response = write_once(
                        api, delete_path, None, admin_token, 'DELETE',
                        lambda: {'deleted': True} if get_event(api, crud_event_id, admin_token) is None else None,
                        'Cleaning up unreferenced CRUD QA event', progress)
                    report['crudEventDeleted'] = response is None or response.get('deleted') is True
        except Exception as error:
            report['errors'].append('CRUD event cleanup: ' + str(error))

    for event_id in extra_qa_event_ids or []:
        if event_id == crud_event_id:
            continue
        try:
            event = get_event(api, event_id, admin_token)
            if event:
                delete_path = '/events/' + str(event_id)
                if ('DELETE', delete_path) in skip_writes:
                    report['errors'].append('unexpected QA event cleanup skipped to avoid retrying uncertain deletion')
                else:
                    response = write_once(
                        api, delete_path, None, admin_token, 'DELETE',
                        lambda: {'deleted': True} if get_event(api, event_id, admin_token) is None else None,
                        'Cleaning up unexpectedly created QA event', progress)
                    report['crudEventDeleted'] = (
                        response is None or response.get('deleted') is True
                        or report['crudEventDeleted'])
        except Exception as error:
            report['errors'].append('unexpected QA event cleanup: ' + str(error))

    if booking_event_id is not None and admin_token:
        if booking_attempted:
            report['bookingEventPreservedForHistory'] = True
        else:
            try:
                event = get_event(api, booking_event_id, admin_token)
                if event:
                    delete_path = '/events/' + str(booking_event_id)
                    if ('DELETE', delete_path) in skip_writes:
                        report['errors'].append('booking event cleanup skipped to avoid retrying uncertain deletion')
                    else:
                        response = write_once(
                            api, delete_path, None, admin_token, 'DELETE',
                            lambda: {'deleted': True} if get_event(api, booking_event_id, admin_token) is None else None,
                            'Cleaning up unused booking QA event', progress)
                        report['bookingEventDeleted'] = response is None or response.get('deleted') is True
            except Exception as error:
                report['errors'].append('booking event cleanup: ' + str(error))
    return report


def verify(api, admin_email='admin@example.invalid', admin_password='secret',
           progress=report_step):
    current_step = 'backend warm-up'
    admin_token = owner_token = None
    crud_event_id = booking_event_id = booking_id = None
    booking_attempted = False
    extra_qa_event_ids = []

    def announce(message):
        nonlocal current_step
        current_step = message
        progress(message)

    try:
        warm_up(api, announce)

        current_step = 'administrator authentication'
        announce(current_step)
        login = api('/auth/login', {'email': admin_email, 'password': admin_password},
                    method='POST')
        if login.get('user', {}).get('role') != 'ADMIN' or not login.get('accessToken'):
            raise PermissionError('Administrator authentication required')
        admin_token = login['accessToken']

        current_step = 'read demonstration catalogue'
        announce(current_step)
        before = api('/events', token=admin_token, method='GET')
        demo_codes_before = sorted({
            row['eventCode'] for row in before
            if str(row.get('eventCode', '')).upper().startswith('DEMO-')
        })
        if demo_codes_before != DEMO_CODES:
            missing = sorted(set(DEMO_CODES) - set(demo_codes_before))
            extra = sorted(set(demo_codes_before) - set(DEMO_CODES))
            raise VerificationFailure(f'Demo catalogue mismatch; missing={missing}, extra={extra}')

        suffix = uuid.uuid4().hex[:10].upper()
        created_at = datetime.now(timezone.utc)
        event_date = (created_at + timedelta(days=30)).replace(microsecond=0)
        date_time = event_date.isoformat().replace('+00:00', 'Z')
        crud_code = 'QA-CRUD-' + suffix
        booking_code = 'QA-BOOK-' + suffix

        crud_body = {
            'eventCode': crud_code,
            'name': '[QA] CRUD Verification Event ' + suffix,
            'venue': 'QA Venue, Test City',
            'category': 'Workshop',
            'dateTime': date_time,
            'ticketPrice': '123.45',
            'seatsAvailable': 5,
        }
        created = write_once(
            api, '/events', crud_body, admin_token, 'POST',
            lambda: get_event_by_code(api, crud_code, admin_token),
            f'Creating dedicated CRUD QA event {crud_code}', announce)
        crud_event_id = created['id']
        assert_fields(created, crud_body, 'Created CRUD event')
        persisted = get_event(api, crud_event_id, admin_token)
        assert_fields(persisted, crud_body, 'Persisted CRUD event')

        update_body = {
            'eventCode': crud_code,
            'name': '[QA] Updated CRUD Verification Event ' + suffix,
            'venue': 'QA Updated Venue, Test City',
            'category': 'Conference',
            'dateTime': date_time,
            'ticketPrice': '149.50',
        }
        updated = write_once(
            api, '/events/' + str(crud_event_id), update_body, admin_token, 'PUT',
            lambda: (lambda event: event if event and all(
                values_equal(event.get(key), value, key) for key, value in update_body.items()
            ) else None)(get_event(api, crud_event_id, admin_token)),
            f'Updating dedicated CRUD QA event {crud_code}', announce)
        assert_fields(updated, update_body, 'Updated CRUD event')
        persisted_updated = get_event(api, crud_event_id, admin_token)
        assert_fields(persisted_updated, update_body, 'Persisted updated CRUD event')

        add_body = {'seats': 3}
        seats_added = write_once(
            api, '/events/' + str(crud_event_id) + '/add-seats', add_body,
            admin_token, 'POST',
            lambda: (lambda event: event if event and event.get('seatsAvailable') == 8 else None)(
                get_event(api, crud_event_id, admin_token)),
            f'Adding seats to CRUD QA event {crud_code}', announce)
        assert_fields(seats_added, {'seatsAvailable': 8}, 'Seat-addition response')
        persisted_seats = get_event(api, crud_event_id, admin_token)
        assert_fields(persisted_seats, {'seatsAvailable': 8}, 'Persisted seat addition')

        owner_login = register(api, 'owner', announce)
        other_login = register(api, 'other', announce)
        owner_token = owner_login['accessToken']
        other_token = other_login['accessToken']

        forbidden_code = 'QA-FORBIDDEN-' + suffix
        forbidden_body = dict(crud_body, eventCode=forbidden_code)
        status, unexpected = write_status_once(
            api, '/events', forbidden_body, owner_token, 'POST', {403},
            lambda: get_event_by_code(api, forbidden_code, admin_token),
            f'Checking ordinary-user event creation restriction for {forbidden_code}', announce)
        if unexpected:
            if unexpected.get('id') is not None:
                extra_qa_event_ids.append(unexpected['id'])
            raise VerificationFailure('Ordinary user created a QA event')
        ordinary_create = status
        if ordinary_create != 403:
            raise VerificationFailure(
                f'Ordinary-user creation returned HTTP {ordinary_create}, expected 403')

        ordinary_update, _ = write_status_once(
            api, '/events/' + str(crud_event_id),
            dict(update_body, name='[QA] Unauthorized edit'),
            owner_token, 'PUT', {403},
            lambda: (lambda event: event if event and event.get('name') == '[QA] Unauthorized edit' else None)(
                get_event(api, crud_event_id, admin_token)),
            'Checking ordinary-user event update restriction', announce)
        if ordinary_update != 403:
            raise VerificationFailure(
                f'Ordinary-user update returned HTTP {ordinary_update}, expected 403')
        ordinary_add, _ = write_status_once(
            api, '/events/' + str(crud_event_id) + '/add-seats', {'seats': 1},
            owner_token, 'POST', {403},
            lambda: (lambda event: event if event and event.get('seatsAvailable') == 9 else None)(
                get_event(api, crud_event_id, admin_token)),
            'Checking ordinary-user seat-addition restriction', announce)
        if ordinary_add != 403:
            raise VerificationFailure(
                f'Ordinary-user add-seats returned HTTP {ordinary_add}, expected 403')
        ordinary_delete, _ = write_status_once(
            api, '/events/' + str(crud_event_id), None, owner_token, 'DELETE', {403},
            lambda: {'deleted': True} if get_event(api, crud_event_id, admin_token) is None else None,
            'Checking ordinary-user event deletion restriction', announce)
        if ordinary_delete != 403:
            raise VerificationFailure(
                f'Ordinary-user delete returned HTTP {ordinary_delete}, expected 403')

        booking_body = {
            'eventCode': booking_code,
            'name': '[QA] Booking Verification Event ' + suffix,
            'venue': 'QA Booking Venue, Test City',
            'category': 'Workshop',
            'dateTime': date_time,
            'ticketPrice': '149.50',
            'seatsAvailable': 5,
        }
        booking_event = write_once(
            api, '/events', booking_body, admin_token, 'POST',
            lambda: get_event_by_code(api, booking_code, admin_token),
            f'Creating separate booking QA event {booking_code}', announce)
        booking_event_id = booking_event['id']
        assert_fields(booking_event, booking_body, 'Created booking QA event')

        booking_attempted = True
        booking_response = write_once(
            api, '/events/' + str(booking_event_id) + '/book',
            {'tickets': 1}, owner_token, 'POST',
            lambda: (lambda rows: next((row for row in rows
                                        if str(row.get('eventId')) == str(booking_event_id)
                                        and row.get('tickets') == 1
                                        and row.get('status') == 'CONFIRMED'), None))(
                                            api('/bookings/me', token=owner_token, method='GET')),
            f'Booking one ticket on booking QA event {booking_code}', announce)
        booking_id = booking_response['id']
        assert_fields(booking_response, {
            'eventId': booking_event_id,
            'tickets': 1,
            'totalPrice': '149.50',
            'status': 'CONFIRMED',
        }, 'Booking response')
        seats_after_booking = get_event(api, booking_event_id, admin_token)
        assert_fields(seats_after_booking, {'seatsAvailable': 4}, 'Inventory after booking')

        cross_status, _ = write_status_once(
            api, '/bookings/' + str(booking_id) + '/cancel', None,
            other_token, 'POST', {403, 404},
            lambda: (lambda row: row if row and row.get('status') == 'CANCELLED' else None)(
                get_booking(api, booking_id, owner_token)),
            'Checking cross-account cancellation restriction', announce)

        cancelled = write_once(
            api, '/bookings/' + str(booking_id) + '/cancel', None,
            owner_token, 'POST',
            lambda: (lambda row: row if row and row.get('status') == 'CANCELLED' else None)(
                get_booking(api, booking_id, owner_token)),
            'Cancelling owner booking', announce)
        assert_fields(cancelled, {'status': 'CANCELLED'}, 'Cancellation response')
        history = get_booking(api, booking_id, owner_token)
        assert_fields(history, {'status': 'CANCELLED'}, 'Persisted booking history')
        seats_after_cancel = get_event(api, booking_event_id, admin_token)
        assert_fields(seats_after_cancel, {'seatsAvailable': 5}, 'Inventory after cancellation')

        duplicate_status, _ = write_status_once(
            api, '/bookings/' + str(booking_id) + '/cancel', None,
            owner_token, 'POST', {409},
            lambda: None,
            'Checking duplicate cancellation rejection', announce)

        searches = {}
        filter_parameters = {
            'name': {'name': '[QA] Updated CRUD Verification Event'},
            'venue': {'venue': 'QA Updated Venue'},
            'category': {'category': 'Conference'},
            'startDate': {'startDate': (event_date - timedelta(days=1)).isoformat().replace('+00:00', 'Z')},
            'endDate': {'endDate': (event_date + timedelta(days=1)).isoformat().replace('+00:00', 'Z')},
            'minPrice': {'minPrice': '149.50'},
            'maxPrice': {'maxPrice': '149.50'},
            'combined': {
                'name': '[QA] Updated CRUD Verification Event',
                'venue': 'QA Updated Venue',
                'category': 'Conference',
                'startDate': (event_date - timedelta(days=1)).isoformat().replace('+00:00', 'Z'),
                'endDate': (event_date + timedelta(days=1)).isoformat().replace('+00:00', 'Z'),
                'minPrice': '149.50',
                'maxPrice': '149.50',
            },
        }
        for label, params in filter_parameters.items():
            current_step = 'search filter: ' + label
            announce(current_step)
            rows = api('/events/search?' + urlencode(params), token=owner_token, method='GET')
            assert_search_rows(label, rows, crud_event_id, params)
            searches[label] = [row['id'] for row in rows]

        current_step = 'delete unreferenced CRUD QA event'
        deleted = write_once(
            api, '/events/' + str(crud_event_id), None, admin_token, 'DELETE',
            lambda: {'deleted': True} if get_event(api, crud_event_id, admin_token) is None else None,
            current_step, announce)
        remaining = api('/events', token=admin_token, method='GET')
        if any(str(row.get('id')) == str(crud_event_id) for row in remaining):
            raise VerificationFailure('CRUD QA event remained after deletion')

        after_codes = sorted({
            row['eventCode'] for row in remaining
            if str(row.get('eventCode', '')).upper().startswith('DEMO-')
        })
        if after_codes != demo_codes_before:
            raise VerificationFailure('Demonstration event-code set changed during verification')

        return {
            'administratorRole': login['user']['role'],
            'crudEventCode': crud_code,
            'crudEventCreated': True,
            'crudEventUpdated': True,
            'crudSeatsAdded': True,
            'crudEventDeletedAndAbsent': True,
            'bookingEventCode': booking_code,
            'bookingEventPreservedForHistory': True,
            'ordinaryCreateStatus': ordinary_create,
            'ordinaryUpdateStatus': ordinary_update,
            'ordinaryAddSeatsStatus': ordinary_add,
            'ordinaryDeleteStatus': ordinary_delete,
            'crossAccountCancelStatus': cross_status,
            'duplicateCancelStatus': duplicate_status,
            'booking': {
                'status': history.get('status'),
                'totalPrice': history.get('totalPrice'),
                'seatsAfterBooking': seats_after_booking.get('seatsAvailable'),
                'seatsAfterCancellation': seats_after_cancel.get('seatsAvailable'),
            },
            'searches': searches,
            'demonstrationCodesBefore': demo_codes_before,
            'demonstrationCodesAfter': after_codes,
        }
    except PermissionError:
        raise
    except Exception as error:
        failed_step = current_step
        skip_writes = set()
        if isinstance(error, UncertainWrite):
            skip_writes.add((error.method, error.path))
        cleanup_report = cleanup(
            api, admin_token, crud_event_id,
            booking_event_id,
            booking_id, owner_token, booking_attempted,
            extra_qa_event_ids, skip_writes, announce)
        raise VerificationFailure(
            f'Failed during "{failed_step}": {error}', cleanup_report
        ) from error


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--production', action='store_true', required=True)
    parser.parse_args()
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
        print(json.dumps({'status': 'PASSED', 'result': result}, indent=2))
    except PermissionError as error:
        sys.exit(str(error))
    except VerificationFailure as error:
        print(json.dumps({
            'status': 'FAILED',
            'error': str(error),
            'cleanup': error.cleanup_report,
        }, indent=2), file=sys.stderr)
        sys.exit(1)
    except ApiHttpError as error:
        print(json.dumps({
            'status': 'FAILED',
            'error': str(error),
            'cleanup': {'errors': ['No further write was retried. Inspect the reported step and QA identifiers.']},
        }, indent=2), file=sys.stderr)
        sys.exit(1)
    except (EOFError, OSError, KeyError, TypeError, ValueError, getpass.GetPassWarning) as error:
        sys.exit(f'Stopped: {error}')


if __name__ == '__main__':
    main()
