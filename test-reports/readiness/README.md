# Readiness run

Application revision e60a230. Windows, Docker, disposable PostgreSQL 17 and Chrome. The backend did not change from 431ea3d. The final frontend run includes the logout fix.

| Evidence | Passed | Failed | Errors | Skipped |
| --- | ---: | ---: | ---: | ---: |
| [Maven Surefire summaries](surefire.txt) | 191 | 0 | 0 | 0 |
| [Vitest JSON](vitest.json) | 26 | 0 | 0 | 0 |
| [Offline demo tests](demo.txt) | 3 | 0 | 0 | 0 |

[JaCoCo CSV](jacoco.csv) and the report XML totals gave 467 of 501 lines (93.2%) and 148 of 206 branches (71.8%). The CSV contains class-level counts. Vitest suite paths are repository-relative. Surefire summaries were concatenated without raw environment or application logs.

Run `./mvnw.cmd -B -ntp clean verify` in backend. In frontend run `npm.cmd ci`, `npm.cmd test -- --reporter=default --reporter=json --outputFile.json=coverage/readiness.json`, `npm.cmd run build` and `npm.cmd audit --json`. At the root run `python -B -m unittest discover -s scripts -v` and `docker build -t eventcraft-backend:readiness ./backend`.

The first install encountered a Windows native module lock. Stopping the local Vite server allowed the clean install. The development server was restored. The [npm result](npm-audit.json) and [OSV version matches](osv.json) have different scopes. OSV output records public Maven coordinates and returned advisory IDs. See the [verification record](../../docs/production-verification.md) for coverage limitations, browser observations and outstanding work.

## Live verification update

The clean frontend rerun passed 26 Vitest cases, the Vite production build passed, and `npm audit --omit=dev` found 0 vulnerabilities. Stopping PIDs 7604 and 27036 (the local Vite/npm pair) and PID 33340 (the local UI-check server) released the Lightning CSS native-module lock; no package version was changed.

Actual Chrome verification at revision `e60a230` registered a synthetic customer, reached `/events` through automatic login, booked 2 DEMO-HYD tickets for the server-confirmed ₹1,500.00 total, refreshed My bookings, cancelled the booking and observed the exact 120-seat inventory restoration. A sold-out card, a 3-seat card and a free card were also verified.

After repeated live discovery observations, `/events` reported exactly 16 `[Demo]` cards. The page included the sold-out DEMO-BAT event, limited DEMO-LAUGH inventory, free DEMO-ART and DEMO-MEET events, and the 120-seat DEMO-HYD event used for booking verification.

## Remaining-verification script

`scripts/verify_production_remaining.py` has 4 passing offline tests:

- Administrator-role authentication stops before mutations.
- Demonstration event codes are listed before and after the isolated verification flow.
- Wrong search rows are rejected, and cleanup removes only the dedicated temporary event.

The script is not credential-gated evidence until it is run by the administrator with the private terminal command documented in [the production verification record](../../docs/production-verification.md).
