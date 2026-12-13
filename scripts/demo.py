"""Opt-in EventCraft demo catalogue. Python 3.11+, standard library only."""
import argparse
import getpass
import json
import os
import sys
import warnings
from datetime import datetime, timedelta, timezone
from http.client import HTTPSConnection

HOST = 'eventcraft-backend-n0hq.onrender.com'
IST = timezone(timedelta(hours=5, minutes=30))
# Stable key, title, type, venue, days ahead, local hour, rupees, initial seats
EVENTS = [
    ('HYD', 'Hyderabad Music Festival', 'Concert', 'Lakefront Arena, Hyderabad', 35, 18, 750, 120),
    ('TECH', 'AI and Technology Summit', 'Conference', 'Innovation Hall, Bengaluru', 38, 9, 2499, 250),
    ('BAT', 'Champions Cricket League', 'Sports', 'City Oval, Pune', 42, 16, 450, 0),
    ('LAUGH', 'Telugu Comedy Night', 'Theatre', 'Lotus Stage, Vijayawada', 46, 20, 399, 3),
    ('WEB', 'Full Stack Developer Workshop', 'Workshop', 'Code Studio, Chennai', 49, 10, 899, 24),
    ('ART', 'Digital Art Exhibition', 'Exhibition', 'Prism Gallery, Mumbai', 53, 11, 0, 160),
    ('RAGA', 'Classical Music Evening', 'Concert', 'River Hall, Varanasi', 57, 19, 350, 80),
    ('MEET', 'Startup Networking Meetup', 'Networking', 'Founders Loft, Gurugram', 60, 17, 0, 50),
    ('AI', 'Future of Artificial Intelligence Conference', 'Conference', 'Summit Centre, Delhi', 64, 9, 3999, 300),
    ('GOAL', 'National Football Championship', 'Sports', 'Eastern Grounds, Kolkata', 69, 16, 250, 1500),
    ('DANCE', 'Cultural Dance Festival', 'Festival', 'Heritage Court, Jaipur', 73, 18, 199, 400),
    ('LENS', 'Photography Masterclass', 'Workshop', 'Light Studio, Kochi', 77, 8, 1199, 18),
    ('INDIE', 'Indie Music Live', 'Concert', 'Hilltop Stage, Shillong', 81, 19, 650, 150),
    ('BIZ', 'Entrepreneurship Summit', 'Conference', 'Trade Forum, Ahmedabad', 87, 10, 1599, 320),
    ('TALES', 'Theatre Storytelling Evening', 'Theatre', 'Garden Playhouse, Lucknow', 91, 18, 299, 60),
    ('DUSK', 'Acoustic Sunset Concert', 'Concert', 'Coastal Pavilion, Panaji', 98, 17, 999, 90),
]


def catalogue(now):
    day = now.astimezone(IST).replace(minute=0, second=0, microsecond=0)
    return [
        dict(eventCode='DEMO-' + key, name='[Demo] ' + title, category=kind,
             venue=venue, dateTime=(day.replace(hour=hour) + timedelta(days=days)).isoformat(),
             ticketPrice=price, seatsAvailable=seats)
        for key, title, kind, venue, days, hour, price, seats in EVENTS
    ]


def provision(api, credentials):
    login = api('/auth/login', credentials)
    if login['user']['role'] != 'ADMIN' or not login.get('accessToken'):
        raise PermissionError('Administrator access required')
    token = login['accessToken']
    existing = api('/events', token=token)
    codes = {row['eventCode'].strip().upper() for row in existing}
    names = {row['name'].strip().casefold() for row in existing}
    created = 0
    for event in catalogue(datetime.now(IST)):
        if event['eventCode'] in codes or event['name'].casefold() in names:
            continue
        result = api('/events', event, token)
        if result['eventCode'] != event['eventCode']:
            raise ValueError('Unexpected response')
        created += 1
    return created


def production(path, body=None, token=None):
    # Direct TLS connection. Never follow redirects or replay uncertain writes.
    connection = HTTPSConnection(HOST, timeout=90)
    headers = {'Content-Type': 'application/json'}
    if token:
        headers['Authorization'] = 'Bearer ' + token
    try:
        connection.request('GET' if body is None else 'POST', '/api' + path,
                           None if body is None else json.dumps(body), headers)
        response = connection.getresponse()
        if response.status not in (200, 201):
            sys.exit(f'Stopped at {path} (HTTP {response.status}). Check listings before rerunning.')
        return json.load(response)
    finally:
        connection.close()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--production', action='store_true', required=True)
    parser.parse_args()
    print(f'Creating missing fictional listings on https://{HOST}')
    warnings.simplefilter('error', getpass.GetPassWarning)
    try:
        email = os.getenv('EVENTCRAFT_DEMO_ADMIN_EMAIL') or getpass.getpass('Admin email (hidden): ')
        password = os.getenv('EVENTCRAFT_DEMO_ADMIN_PASSWORD') or getpass.getpass('Admin password: ')
        if not email.strip() or not password:
            sys.exit('Both credentials are required.')
        count = provision(production, dict(email=email.strip(), password=password))
        print(f'Created {count}, skipped {len(EVENTS) - count}. Existing records unchanged.')
    except (EOFError, OSError, ValueError, KeyError, TypeError, getpass.GetPassWarning):
        sys.exit('Stopped. Check terminal, administrator access and existing listings before rerunning.')


if __name__ == '__main__':
    main()
