"""Credential-gated verification of remaining EventCraft production behavior."""
import argparse
import getpass
import json
import os
import secrets
import uuid
import warnings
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


def register(api, label):
    suffix = uuid.uuid4().hex
    email = f'eventcraft-{label}-{suffix}@example.invalid'
    password = 'Verification!' + secrets.token_urlsafe(18)
    api('/auth/register', {'name': f'EventCraft {label}', 'email': email, 'password': password})
    login = api('/auth/login', {'email': email, 'password': password})
    return login


def verify(api, admin_email='admin@example.invalid', admin_password='secret'):
    login = api('/auth/login', {'email': admin_email, 'password': admin_password})
    if login.get('user', {}).get('role') != 'ADMIN' or not login.get('accessToken'):
        raise PermissionError('Administrator authentication required')
    admin_token = login['accessToken']

    before = api('/events', token=admin_token)
    demo_codes_before = sorted({
        row['eventCode'] for row in before
        if row['eventCode'].upper().startswith('DEMO-')
    })

    suffix = uuid.uuid4().hex[:8].upper()
    temporary_code = f'QA-TEMP-{suffix}'
    created_at = datetime.now(timezone.utc)
    date_time = (created_at + timedelta(days=30)).replace(microsecond=0).isoformat().replace('+00:00', 'Z')
    temp = api('/events', {
        'eventCode': temporary_code,
        'name': '[QA] Temporary Verification Event',
        'venue': 'QA Venue, Test City',
        'category': 'Workshop',
        'dateTime': date_time,
        'ticketPrice': '123.45',
        'seatsAvailable': 5,
    }, admin_token)

    temp_id = temp['id']
    api('/events/' + str(temp_id), {
        'eventCode': temporary_code,
        'name': '[QA] Updated Temporary Verification Event',
        'venue': 'QA Updated Venue, Test City',
        'category': 'Conference',
        'dateTime': date_time,
        'ticketPrice': '149.50',
    }, admin_token, 'PUT')
    api('/events/' + str(temp_id) + '/add-seats', {'seats': 3}, admin_token)
    api('/events/' + str(temp_id), method='DELETE', token=admin_token)

    owner_login = register(api, 'owner')
    other_login = register(api, 'other')
    owner_token = owner_login['accessToken']
    other_token = other_login['accessToken']

    hydro = next((row for row in before if row['eventCode'].upper() == 'DEMO-HYD'), None)
    if hydro is None:
        raise RuntimeError('DEMO-HYD is missing; preservation check stopped')
    hydro_id = hydro['id']

    ordinary_create = expected_status(api, '/events', {
        'eventCode': f'QA-FORBIDDEN-{suffix}',
        'name': '[QA] Forbidden Event',
        'venue': 'Forbidden Venue',
        'category': 'Workshop',
        'dateTime': date_time,
        'ticketPrice': '1.00',
        'seatsAvailable': 1,
    }, owner_token, {403})
    ordinary_update = expected_status(api, '/events/' + str(hydro_id), {
        'eventCode': hydro['eventCode'],
        'name': hydro['name'],
        'venue': hydro['venue'],
        'category': hydro['category'],
        'dateTime': hydro['dateTime'],
        'ticketPrice': str(hydro['ticketPrice']),
    }, owner_token, {403}, 'PUT')
    ordinary_delete = expected_status(api, '/events/' + str(hydro_id), None, owner_token, {403}, 'DELETE')
    ordinary_add_seats = expected_status(api, '/events/' + str(hydro_id) + '/add-seats',
                                        {'seats': 1}, owner_token, {403})

    booking = api('/events/' + str(hydro_id) + '/book', {'tickets': 1}, owner_token)
    booking_id = booking['id']
    cross_account_cancel = expected_status(api, '/bookings/' + str(booking_id) + '/cancel',
                                           None, other_token, {403, 404}, 'POST')
    api('/bookings/' + str(booking_id) + '/cancel', None, owner_token, 'POST')
    duplicate_cancel = expected_status(api, '/bookings/' + str(booking_id) + '/cancel',
                                       None, owner_token, {409}, 'POST')

    searches = {}
    def search(params):
        path = '/events/search?' + urlencode(params)
        return api(path, token=owner_token)

    searches['name'] = search({'name': 'Hyderabad'})
    searches['venue'] = search({'venue': 'Lakefront'})
    searches['category'] = search({'category': 'Concert'})
    searches['startDate'] = search({
        'startDate': (created_at - timedelta(days=1)).isoformat().replace('+00:00', 'Z')
    })
    searches['endDate'] = search({
        'endDate': (created_at + timedelta(days=120)).isoformat().replace('+00:00', 'Z')
    })
    searches['price'] = search({'minPrice': '700', 'maxPrice': '800'})
    searches['combined'] = search({
        'name': 'Hyderabad',
        'venue': 'Lakefront',
        'category': 'Concert',
        'minPrice': '700',
        'maxPrice': '800',
    })

    after = api('/events', token=admin_token)
    demo_codes_after = sorted({
        row['eventCode'] for row in after
        if row['eventCode'].upper().startswith('DEMO-')
    })

    return {
        'administratorRole': login['user']['role'],
        'temporaryEventCode': temporary_code,
        'temporaryEventCreated': True,
        'temporaryEventUpdated': True,
        'temporarySeatsAdded': True,
        'temporaryEventDeleted': True,
        'ordinaryCreateStatus': ordinary_create,
        'ordinaryUpdateStatus': ordinary_update,
        'ordinaryDeleteStatus': ordinary_delete,
        'ordinaryAddSeatsStatus': ordinary_add_seats,
        'crossAccountCancelStatus': cross_account_cancel,
        'duplicateCancelStatus': duplicate_cancel,
        'searches': searches,
        'demonstrationCodesBefore': demo_codes_before,
        'demonstrationCodesAfter': demo_codes_after,
    }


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
    except ApiHttpError as error:
        sys.exit(str(error))
    except (EOFError, OSError, KeyError, TypeError, ValueError, getpass.GetPassWarning) as error:
        sys.exit(f'Stopped: {error}')


if __name__ == '__main__':
    main()
