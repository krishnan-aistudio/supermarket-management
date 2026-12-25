# Supermarket platform

Supermarket management and grocery delivery: online ordering, stock, billing, and a delivery fleet with live tracking.

**Status: Phase 4 of 7.** Customers can shop, pay, and follow their delivery live, on the website and in the Android app.
Delivery partners have an Android app of their own. Staff manage orders and partners through the API until the admin website
in Phase 5.

- [Architecture](docs/architecture.md)
- [Database diagrams](docs/database.md)

## Run it

You need Docker.

1. Copy `.env.example` to `.env`. Fill in the three secrets, and set `FIRST_ADMIN_PHONE` to a mobile number.
2. To use what GitHub has built, download the two image files from the
   [latest build page](https://github.com/krishnan-aistudio/supermarket-management/releases/tag/latest-build), and run
   `docker load -i supermarket-backend-image.tar.gz` and `docker load -i supermarket-website-image.tar.gz`.
   Repeat this for a newer build.
3. Run `docker compose up`. Without those images it builds them from your copy of the code, and `--build` always does.
4. Open the shop at http://localhost:3000, and the API docs at http://localhost:8080/swagger-ui.html

With `DEMO_DATA=true`, an empty database is filled with 61 sample products, stock, banners and a customer with past
orders. Sign in as that customer with the mobile number 9876543210. The sample shop delivers to PIN codes 682001 to 682040,
and the coupon `NILA10` works there. The sample delivery partner is Rahul Das, mobile 9876500001. Payments are pretended: you choose whether each one works.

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

## Download what GitHub built

GitHub builds and tests every change. The newest files from `main` are on the
[latest build page](https://github.com/krishnan-aistudio/supermarket-management/releases/tag/latest-build):

| File | What it is |
|---|---|
| `supermarket-customer.apk` | The shopping app for Android, for testing |
| `supermarket-delivery.apk` | The delivery partner app for Android, for testing |
| `supermarket-website.zip` | The website, ready for a web server |
| `supermarket-backend.jar` | The backend, for Java 21 |
| `supermarket-backend-image.tar.gz`, `supermarket-website-image.tar.gz` | Both as Docker images, see [Run it](#run-it) |

### Try the apps on a phone with a Windows computer

1. Start the backend as described above.
2. Install adb: `winget install Google.PlatformTools`, then open a new terminal.
3. On the phone, turn on **USB debugging** in Developer options. Connect the cable and accept the question on the phone.
4. In the folder with the download, run `adb install -r supermarket-customer.apk`,
   and the same with `supermarket-delivery.apk`
5. Run `adb reverse tcp:8080 tcp:8080`, which lets the phone reach the backend on the computer. Repeat it each time you
   connect the cable.

If the phone has a test build from before this page existed, remove that one first. Once the backend has an address on the
internet, set the repository variable `APP_API_URL` to it, and new builds need no cable.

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

## Work on the Android apps

Open the `android` folder in Android Studio, or use Java 21 and the Android SDK from the command line:

```
cd android
./gradlew testDebugUnitTest
./gradlew :customer:installDebug :delivery:installDebug
```

The debug build looks for the backend at `10.0.2.2:8080`, which is your computer as the emulator sees it. For a real
phone on a USB cable, run `adb reverse tcp:8080 tcp:8080` and put `apiUrl=http://localhost:8080` in
`android/local.properties`. A release build needs `-PreleaseApiUrl=https://…` and your signing key.

## Add products

- **One by one:** `POST /api/v1/admin/products`, then upload pictures to it.
- **From a spreadsheet:** `GET /api/v1/admin/products/import/template` gives a file with the right columns. Fill it in
  and send it to `POST /api/v1/admin/products/import`. A file with mistakes changes nothing, and the reply lists each bad row.

## Set up delivery and coupons

Nobody can order until there is a delivery zone. All of these are in the API docs.

- **Zones:** `POST /api/v1/admin/delivery/zones` sets the PIN codes, smallest order, fee, free delivery and express fee.
- **Times:** `POST /api/v1/admin/delivery/zones/{id}/slots` sets a zone's delivery times and how many orders each can take.
- **Coupons:** `POST /api/v1/admin/coupons`.

## Handle an order

| Step | Call under `/api/v1/admin` |
|---|---|
| See new orders | `GET /orders`, filtered by status, date or payment |
| Accept, or refuse | `POST /orders/{id}/confirm`, `POST /orders/{id}/cancel` |
| Pick and pack | `POST /orders/{id}/start-picking`, `/pack` with what was missing, `/ready` |
| Deliver | Happens by itself once it is ready, see below. By hand: `POST /delivery/assign` |
| Finish a delivery for a partner | `POST /orders/{id}/delivery-status` |
| Print the invoice | `GET /orders/{id}/invoice`, once the goods have left the store |
| Refund | `POST /orders/{id}/refunds`, and `POST /refunds/{id}/paid` after giving back cash |
| Answer complaints | `GET /order-issues`, then `/order-issues/{id}/approve` or `/reject` |

## Deliver orders

1. Register each partner with `POST /api/v1/admin/delivery/partners`: phone number, licence, vehicle, how much it carries and
   where they work. Then add their photo and licence document.
2. The partner signs in to the delivery app with that number and taps **Go online**.
3. Mark an order as ready with `POST /api/v1/admin/orders/{id}/ready`. The partner who can be there soonest is asked, and
   accepts or declines. To choose yourself, look at `GET /api/v1/admin/delivery/orders/{id}/candidates` and use
   `POST /api/v1/admin/delivery/assign`.
4. The customer follows the delivery on the order's page, and reads out the four digits shown there at the door.

`PUT /api/v1/admin/delivery/settings` turns automatic offers off, sets how long partners have to answer, and sets what they
earn for each delivery and kilometre. The app shows earnings only when you set them.

To try it alone: sign in to the website as the sample customer and to the delivery app as the sample partner, place an
express order, and take it through the steps above.

## Take real payments

1. Open a [Razorpay](https://razorpay.com) account and create test keys first.
2. In `.env`, set `PAYMENT_PROVIDER=razorpay`, `RAZORPAY_KEY_ID` and `RAZORPAY_KEY_SECRET`.
3. In the Razorpay dashboard, add a webhook for `https://<your address>/api/v1/payments/webhook` with the events
   `payment.captured`, `payment.failed`, `refund.processed` and `refund.failed`. Put its secret in `RAZORPAY_WEBHOOK_SECRET`.
4. Turn on automatic capture, and try a payment and a refund with the test keys before switching to live ones.

Set the store's GSTIN before the first sale, because only then is the bill called a tax invoice. `DELIVERY_GST_RATE` is the
GST inside the delivery fee. It is 18% unless you change it: ask your accountant.

## Turn on maps

Customers can always save their position with their address. To also let them choose it on a map,
and to show deliveries on one, create a Google Maps key.

- **Website:** `GOOGLE_MAPS_API_KEY` in `.env`. Restrict it to your site and the Maps JavaScript API.
- **Android:** `mapsApiKey=…` in `android/local.properties`, and for the builds on GitHub the repository secret
  `ANDROID_MAPS_API_KEY`. Restrict it to both apps (`com.supermarket.customer`, `com.supermarket.delivery`) and the Maps SDK
  for Android.

## Send messages to phones

Without this, partners hear about new deliveries only while the app is open, and customers see changes only on the order's page.

1. Create a project in the [Firebase console](https://console.firebase.google.com) and add two Android apps to it:
   `com.supermarket.customer` and `com.supermarket.delivery`.
2. Download `google-services.json` and put it in the `android` folder. For the builds on GitHub, make its content the
   repository secret `GOOGLE_SERVICES_JSON`.
3. Under Project settings, Service accounts, create a private key. Turn the file into one line of base64, and set it as
   `FCM_SERVICE_ACCOUNT` in `.env`, with `PUSH_PROVIDER=fcm`. Keep that file secret.

## Send real SMS

Set `SMS_PROVIDER=msg91`, `MSG91_AUTH_KEY` and `MSG91_OTP_TEMPLATE_ID`. India's DLT rules require a registered sender and
an approved template that contains `##OTP##`.
