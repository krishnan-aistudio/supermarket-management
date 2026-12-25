# Supermarket platform

Supermarket management and grocery delivery: online ordering, stock, billing, and a delivery fleet with live tracking.

**Status: Phase 1 of 7.** The backend foundation is done: the full database, sign-in, roles, customer profiles and
addresses, staff accounts and the audit trail. The apps and the shopping features come in later phases.

- [Architecture](docs/architecture.md)
- [Database diagrams](docs/database.md)

## Run it

You need Docker.

1. Copy `.env.example` to `.env`. Fill in the three secrets, and set `FIRST_ADMIN_PHONE` to a mobile number.
2. Run `docker compose up --build`.
3. Open the API docs at http://localhost:8080/swagger-ui.html

In development no SMS is sent. Codes appear in the log: `docker compose logs backend | grep "code for"`.
Emails appear at http://localhost:8025.

### Sign in as the first administrator

The account starts without a password.

1. `POST /api/v1/auth/password/forgot` with the phone number. Take the code from the log.
2. `POST /api/v1/auth/password/reset` with the `challengeId`, the code and a new password.
3. `POST /api/v1/auth/login` with the phone number and password. Take the second code from the log.
4. `POST /api/v1/auth/verify-otp` with the `challengeId` and code. The reply has your access token.
5. In the API docs, choose **Authorize** and paste the token.

New staff set their password the same way.

## Work on the backend

You need Java 21, Maven 3.9 and Docker.

```
cd backend
mvn test      # unit and architecture tests, a few seconds
mvn verify    # adds integration tests against real PostgreSQL and Redis
```

Change the database only by adding a new file to `src/main/resources/db/migration`. Never edit one that has been
released. Then run `python3 docs/generate-erd.py` from the repository root to update the diagrams.

## Send real SMS

Set `SMS_PROVIDER=msg91`, `MSG91_AUTH_KEY` and `MSG91_OTP_TEMPLATE_ID`. India's DLT rules require a registered sender and
an approved template that contains `##OTP##`.
