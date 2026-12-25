# Supermarket platform

Supermarket management and grocery delivery: online ordering, stock, billing, and a delivery fleet with live tracking.

**Status: Phase 2 of 7.** Customers can browse the shop on the website and in the Android app, and manage their account.
The backend has the catalogue, stock and purchasing behind it. There is no cart yet: ordering and payment are Phase 3.
Staff work with products and stock through the API until the admin website in Phase 5.

- [Architecture](docs/architecture.md)
- [Database diagrams](docs/database.md)

## Run it

You need Docker.

1. Copy `.env.example` to `.env`. Fill in the three secrets, and set `FIRST_ADMIN_PHONE` to a mobile number.
2. Run `docker compose up --build`.
3. Open the shop at http://localhost:3000, and the API docs at http://localhost:8080/swagger-ui.html

With `DEMO_DATA=true`, an empty database is filled with 61 sample products, stock, banners and a customer with past
orders. Sign in as that customer with the mobile number 9876543210.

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

When an endpoint changes, update the API document and the website's types, or CI fails:

```
cd backend && mvn verify -Dit.test=ApiDocumentIT -DupdateApiDocument=true
cd ../web && npm run generate
```

## Work on the website

You need Node 22, and the backend running.

```
cd web
npm install
npm run dev     # http://localhost:5173, sends API calls to localhost:8080
npm test
npm run lint
```

## Work on the Android app

Open the `android` folder in Android Studio, or use Java 21 and the Android SDK from the command line:

```
cd android
./gradlew testDebugUnitTest
./gradlew :customer:installDebug
```

The debug build looks for the backend at `10.0.2.2:8080`, which is your computer as the emulator sees it. For a real
phone on a USB cable, run `adb reverse tcp:8080 tcp:8080` and put `apiUrl=http://localhost:8080` in
`android/local.properties`. A release build needs `-PreleaseApiUrl=https://…` and your signing key.

## Add products

- **One by one:** `POST /api/v1/admin/products`, then upload pictures to it.
- **From a spreadsheet:** `GET /api/v1/admin/products/import/template` gives a file with the right columns. Fill it in
  and send it to `POST /api/v1/admin/products/import`. A file with mistakes changes nothing, and the reply lists each bad row.

## Turn on maps

Customers can always save their position with their address. To also let them choose it on a map, create a Google Maps key.

- **Website:** `GOOGLE_MAPS_API_KEY` in `.env`. Restrict it to your site and the Maps JavaScript API.
- **Android:** `mapsApiKey=…` in `android/local.properties`. Restrict it to the app and the Maps SDK for Android.

## Send real SMS

Set `SMS_PROVIDER=msg91`, `MSG91_AUTH_KEY` and `MSG91_OTP_TEMPLATE_ID`. India's DLT rules require a registered sender and
an approved template that contains `##OTP##`.
