# Production verification

Audit date: 13 December 2026

Application revision: `e60a230`

The offline script evidence was refreshed at revision 76af99e. The live results below refer to the earlier recorded customer journey.

Production frontend: https://eventcraft-mu.vercel.app

Production API: https://eventcraft-backend-n0hq.onrender.com/api

## Verified public and customer behavior

| Check | Result |
| --- | --- |
| Frontend HTTPS, title and favicon | Passed |
| Direct SPA routes | Passed |
| Unknown route | Passed |
| Protected `/events` route without a session | Passed |
| Protected API `/api/events` without a token | Passed: HTTP 401 |
| Synthetic customer registration | Passed |
| Automatic login after registration | Passed |
| Session restoration after refresh | Passed |
| HYD two-ticket booking | Passed: booking #1, 2 tickets, ₹1,500.00 |
| Booking history after refresh | Passed |
| Booking cancellation | Passed: status `CANCELLED` |
| Exact inventory restoration | Passed: availability returned to 120 after two tickets were restored |
| HYD name search | Passed: 1 matching card |
| Superseded search requests | Passed: stale requests were aborted |
| Sold-out event restriction | Passed: DEMO-BAT displayed as disabled Sold out |
| Limited inventory display | Passed: DEMO-LAUGH displayed 3 seats |
| Free event display | Passed: DEMO-ART displayed ₹0.00 |
| Mobile event layout | Passed at 375px |

## Demonstration catalogue

The authorized API provisioning mechanism and 3 offline provisioning tests passed. Live discovery confirmed all 16 `[Demo]` listings:

- DEMO-HYD Hyderabad Music Festival
- DEMO-TECH AI and Technology Summit
- DEMO-BAT Champions Cricket League
- DEMO-LAUGH Telugu Comedy Night
- DEMO-WEB Full Stack Developer Workshop
- DEMO-ART Digital Art Exhibition
- DEMO-RAGA Classical Music Evening
- DEMO-MEET Startup Networking Meetup
- DEMO-AI Future of Artificial Intelligence Conference
- DEMO-GOAL National Football Championship
- DEMO-DANCE Cultural Dance Festival
- DEMO-LENS Photography Masterclass
- DEMO-INDIE Indie Music Live
- DEMO-BIZ Entrepreneurship Summit
- DEMO-TALES Theatre Storytelling Evening
- DEMO-DUSK Acoustic Sunset Concert

Live discovery reported exactly 16 cards. The final environment contained one sold-out event, one 3-seat limited event, two free events, and one INR 750 event used for the customer journey. The provisioning mechanism was not re-run for this verification phase because it is already complete.

## Endpoint verification

The eleven mandatory endpoints are implemented and covered by the 191-test backend suite. Live authenticated HTTP verification is limited to customer registration, login, event discovery, booking and booking history/cancellation. Administrator-only writes and cross-account cancellation require private production credentials.

## Remaining credential-gated verification

The secure script `scripts/verify_production_remaining.py` has [ten passing offline tests](../test-reports/readiness/python.txt) and prompts for administrator credentials privately.

```powershell
python -B scripts\verify_production_remaining.py --production
```

Run only from the repository root with authorization for production writes. The command prompts for the administrator email and password with hidden terminal input. It does not print credentials, accept them as command-line arguments or write them to files. It creates and edits a temporary event, adds seats and deletes that unreferenced event. A separate event remains in the database with its booking history. The script registers two synthetic customer accounts that also persist, verifies ordinary-user mutation denial, cross-account cancellation denial and duplicate cancellation denial, checks individual and combined search filters, and compares the demonstration event-code set before and after verification.

Not yet executed against production:

- Administrator authentication through this script
- Administrator create, update, add-seats and delete operations
- Ordinary-user event mutation restrictions
- Cross-account booking cancellation
- Duplicate cancellation through the HTTP API
- Individual and combined search filter responses
- Live administrator dashboard screenshots
- Administrator bootstrap disabled state

The bootstrap-disabled state cannot be proved by the public API or browser session alone. Verify it in the Render dashboard and record the deployment environment value as `false`, or leave it explicitly pending manual verification.

## Regression evidence

- Backend: 191 passed, 0 failed, 0 errors, 0 skipped
- Frontend: 26 passed, 0 failed
- Offline provisioning: 3 passed
- Remaining-verification script: 10 passed offline
- Docker backend image: passed
- Frontend production build: passed
- npm production dependency audit: 0 vulnerabilities
- Backend JaCoCo: 93.2% lines, 71.8% branches
- Lightning CSS clean-install issue: resolved by stopping identified local Vite/UI-check PIDs; no dependency version change

## Screenshots

Genuine production screenshots are under `screenshots/production/`. Only public or synthetic-customer views are included. No credentials, JWT values or browser storage are included.
