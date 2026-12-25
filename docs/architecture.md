# Architecture

## The system

```mermaid
flowchart LR
    subgraph Clients
        CA["Customer Android<br/>Kotlin, Compose"]
        CW["Customer web<br/>React"]
        AW["Admin and packing web<br/>React"]
        DA["Delivery partner Android<br/>Kotlin, Compose"]
    end
    LB["Load balancer<br/>HTTPS"]
    subgraph Backend
        API["Spring Boot API<br/>REST and WebSocket"]
    end
    PG[("PostgreSQL")]
    RD[("Redis")]
    OS[("Object storage<br/>images, proof of delivery")]
    EXT["MSG91, SMTP, payment gateway,<br/>Google Maps, FCM"]
    CA & CW & AW & DA --> LB --> API
    API --> PG & RD & OS & EXT
```

**One backend, split into modules.** An order touches stock, payment, coupons and delivery. In one application that is one
database transaction; split into services it would be a distributed one, and overselling would become much harder to rule
out. The module rules below keep the option of splitting something out later.

**Several copies can run at once.** The API keeps nothing in memory between requests. Sessions are in PostgreSQL; codes
and rate limits are in Redis. For live tracking, Redis pub/sub tells every copy which order has news, and
the copy that holds the customer's WebSocket sends it on.

**PostgreSQL is the source of truth, and enforces the rules that matter most.** Redis holds only data we can lose.

## Folder structure

```
supermarket-platform/
├── backend/                     Phases 1 to 4
│   ├── src/main/java/com/supermarket/platform/
│   │   ├── common/              Errors, paging, rate limits, validation, request ids
│   │   ├── audit/               Audit trail
│   │   ├── notification/        SMS, email and push messages
│   │   ├── user/                Users, roles, permissions
│   │   ├── customer/            Preferences and address book
│   │   ├── auth/                Codes, passwords, sessions, tokens, security rules
│   │   ├── staff/               Staff accounts, first administrator
│   │   ├── store/               The store's name, address and place on the map
│   │   ├── media/               Checks, resizes and stores pictures
│   │   ├── catalogue/           Products, sizes, categories, brands, banners, spreadsheet import
│   │   ├── inventory/           Stock, batches and expiry, suppliers, purchase orders
│   │   ├── delivery/            Zones, fees and time slots
│   │   ├── marketing/           Coupons
│   │   ├── dispatch/            Delivery partners, assignment, hand-over, live tracking
│   │   ├── payment/             Payments, refunds, Razorpay and the pretend gateway
│   │   ├── cart/                Cart, prices and totals
│   │   ├── order/               Checkout, orders, packing, invoices, complaints
│   │   ├── storefront/          What shoppers see: home, search, filters, recommendations
│   │   └── demo/                Sample shop for development
│   ├── src/main/resources/db/migration/   Flyway, V1 to V13
│   ├── src/test/                Unit, architecture and integration tests
│   └── Dockerfile
├── docs/                        This file, the database diagrams and their generator
├── compose.yaml                 The development stack
│
├── web/                         One npm workspace
│   ├── customer/                Phases 2 to 4: React, Tailwind, React Query. Served by nginx
│   ├── shared/                  API client, session, and types generated from docs/openapi.json
│   └── admin/                   Planned, Phase 5. Includes packing and, in Phase 6, the till
├── android/                     One Gradle build
│   ├── customer/                Phases 2 to 4: Compose, one view model per screen
│   ├── core/                    API client, session, tracking, push messages, colours and components
│   └── delivery/                The delivery partner app
└── infra/                       Planned, Phase 7: cloud definitions, backups, dashboards
```

New backend modules will be `pos` and `report` (6). `marketing` grows in Phase 6.

## Inside a module

| Package | Holds | May use |
|---|---|---|
| `api` | Controllers, request and response records | `application`, `domain` |
| `application` | Use cases and transactions | `domain`, other modules' `application` and `domain` |
| `domain` | Entities and repositories | Only `common` and other modules' `domain` |

Modules never form a cycle. When a lower module needs a higher one to react, it publishes an event: `user` announces a new
customer account, and `customer` creates the profile in the same transaction. `ArchitectureTest` fails the build when any
of these rules is broken.

## Signing in

| Who | How | Session |
|---|---|---|
| Customer, delivery partner | Mobile code. Customers may add a password and use a verified email | 30 days, renewed by use |
| Cashier, inventory, packing | Password | 12 hours |
| Administrator, store manager | Password, then mobile code | 12 hours |

These rules are two columns on the `roles` table. When someone has several roles, the strictest wins.

- **Access token:** a JWT that lasts 15 minutes. Every request also checks that its session is still live, so logout,
  deactivation and role changes work at once rather than up to 15 minutes later. That costs one indexed query.
- **Refresh token:** random, stored only as a hash, and replaced on each use. If an old one appears after 20 seconds, it is
  treated as stolen and the session ends. Within 20 seconds it counts as a retry on a poor connection.
- **Codes:** 6 digits, 5 minutes, 5 guesses, 5 codes an hour per number. Guesses are counted inside Redis in one step, so
  sending many at once does not help an attacker.
- **No account probing:** registration, login and reset give the same reply whether or not an account exists. A verified
  phone is the only way to find out.
- **Staff accounts:** nobody can change their own access, or grant or touch a role with permissions they lack.

Known limit: password reset and the second step both rely on the phone, so someone who takes over an administrator's SIM
gets in. An authenticator app for administrators is planned for Phase 7.

## Products and stock

- **A product has sizes.** Each size (a *variant*) has its own item code, barcode, price and stock. Shoppers search
  products; stock and orders deal in sizes.
- **Every stock change is a row** in a ledger that cannot be edited. The change locks the stock row first, so two tills
  cannot both sell the last packet.
- **The batch that expires first is used first.** Each night, in the store's time zone, expired batches are written off.
- **Search** tries exact words and parts of words first. Only when that finds nothing does it accept spelling mistakes.
- **The home page is cached in Redis for 30 seconds.** The personal rows, such as "Buy again", are never cached.
- **Pictures are never served as uploaded.** They are decoded, turned upright, resized and saved again, which also drops
  hidden data such as where a photo was taken. Production stores them in S3 or a service that speaks its language.
  Azure Blob Storage does not, so using it needs one more class beside `S3ObjectStorage`.
- **Diets:** food is marked vegan, vegetarian, egg or non-vegetarian. The data does not say what is Jain, so a Jain family
  is shown all vegetarian food. That needs its own mark before anyone should rely on it.

## Ordering and paying

```mermaid
stateDiagram-v2
    direction LR
    [*] --> ORDER_PLACED: checkout, stock reserved
    ORDER_PLACED --> ORDER_CONFIRMED: store accepts
    ORDER_CONFIRMED --> PICKING_IN_PROGRESS
    PICKING_IN_PROGRESS --> PACKED: stock taken out
    PACKED --> READY_FOR_DISPATCH
    READY_FOR_DISPATCH --> DELIVERY_ASSIGNED: a partner accepts
    DELIVERY_ASSIGNED --> READY_FOR_DISPATCH: given back
    DELIVERY_ASSIGNED --> PICKED_UP: invoice written
    PICKED_UP --> OUT_FOR_DELIVERY
    OUT_FOR_DELIVERY --> ARRIVING_SOON: within 500 m
    ARRIVING_SOON --> DELIVERED: customer's code
    OUT_FOR_DELIVERY --> DELIVERED
    OUT_FOR_DELIVERY --> DELIVERY_FAILED
    DELIVERY_FAILED --> RETURNED: stock put back
    ORDER_PLACED --> CANCELLED: customer, store or no payment
    ORDER_CONFIRMED --> CANCELLED: customer or store
    PACKED --> CANCELLED: store, stock put back
```

- **Checkout is one transaction.** It locks the stock, reserves it, takes a place in the time slot, uses the coupon and saves
  the order. If any part fails, nothing happened. The app sends the total the customer saw, and a different one is refused.
- **Sending an order twice makes one order.** Each checkout has its own key, and the same key returns the first order.
- **An online order holds its stock for 15 minutes.** Without a payment by then it is cancelled. Money that arrives later is
  sent back by itself.
- **A payment counts only after a check with the gateway's secret.** The app's proof and the webhook lead to the same step,
  which happens once, whichever comes first.
- **Customers do not pay for what was missing.** Packing with less lowers the bill. An online payment is refunded in part, and
  less cash is collected.
- **Customers can cancel until picking starts,** and report problems for 48 hours after delivery.
- **Online refunds go through the gateway and are tried again** when it does not answer. Cash is given back by hand, and staff
  record it. A returned order is not refunded by itself: a manager decides.
- **Invoice numbers have no gaps** and start again each financial year, as in `INV2627-000001`. The invoice keeps the store's
  details as they were that day. CGST and SGST, or IGST for another state, are worked out from the prices, which include GST.
- **Coupons do not change** whether an order is large enough for delivery or for free delivery.

Known gaps: the Razorpay connection was tested against a stand-in, not a real account. There are no GST credit notes for
refunds after the invoice, no offering of substitutes while packing, and no opening hours for express delivery. Offers such as
"buy one, get one" are Phase 6.

## Delivering

An order that is ready is offered to one partner at a time. Express orders go out at once, and orders for a time slot 45
minutes before it starts.

- **Who is asked:** the partner who can be at the door soonest, counting the way to the store, the deliveries they already
  have, and the speed of their vehicle. Someone is left out when they are off duty, work in another zone, have enough
  deliveries, lack the room for the weight, or have a licence that ran out. Distances are straight lines times a factor for
  roads, so no routing service is needed, and arrival times are estimates.
- **Who answers:** the partner has 60 seconds. Then, or after a "no", the next one is asked, and nobody twice within 15
  minutes. Staff can choose someone themselves at any time, also for an order that somebody else has.
- **One order, one partner.** A unique index allows one offered or accepted assignment per order, whatever two people do at
  the same moment.
- **The delivery code** is four digits that only the customer sees, once the order is on its way. It is worked out from a
  secret and the assignment, so it is stored nowhere. After five wrong tries only the store can finish the delivery.

### Live tracking

```mermaid
sequenceDiagram
    participant P as Partner's phone
    participant A as API, any copy
    participant R as Redis
    participant B as API, the copy with the customer
    participant C as Customer
    C->>B: WebSocket, then token and order number
    B->>C: status, partner, position, arrival time
    P->>A: position, every 5 seconds
    A->>R: this order has news
    R->>B: this order has news
    B->>C: status, partner, position, arrival time
    A-->>P: keep sending, or stop
```

- **Positions are sent only from accepting an order until it is delivered.** The app shows a notification all that time. The
  server's reply to each position says whether to go on, and the app stops when the order is delivered, when the partner goes
  off duty and when it is signed out. The server refuses positions from anyone off duty.
- **Who sees what:** a customer sees the partner of their own order, and not while that partner is at another customer's door.
  A partner sees a customer's name, number and address only from accepting the order until it is delivered; the offer shows
  just the area. Going off duty erases the last position, and routes are deleted after 30 days.
- **The access token travels in the first WebSocket message,** not in the address, because addresses end up in logs.
- **Without a WebSocket** the website asks every 30 seconds and the app every 5 instead, so a strict network only makes it slower.
- **Licence documents and delivery photos are private.** They are stored under `private/`, which is never served as a file, and
  staff read them through the API. With S3, deny public access to `private/*` in the bucket's policy.

Known gaps: routes and times do not know about traffic. The website shows changes while it is open, but sends no browser
notifications. An order that is cancelled after it was given back by a partner keeps its invoice until credit notes exist.

## The apps

- **One address for the website and API.** nginx serves the pages and passes `/api` and `/media` to the backend, so
  browsers need no cross-site permission. A strict content security policy limits what the page may load.
- **Sessions:** both apps renew the access token shortly before it expires, one renewal at a time, because each refresh
  token works once. The website keeps tokens in the browser's local storage, which is why the policy above forbids
  foreign scripts. Android encrypts them with a key in the Android Keystore and leaves them out of backups.
- **Filters live in the address bar** on the website, so lists can be shared and the back button works.
- **Position** is asked for in the shopping app only when a customer taps "Use where I am now", and in the delivery app when a
  partner goes online.
- **Push messages** need a Firebase project. Without one, both apps still show everything while they are open: the delivery
  app asks for new offers every 5 seconds and makes a sound.
- **Maps** need a Google Maps key. Without one, the way is drawn as a line with the distance and arrival time. Directions open
  in the Google Maps app either way.

- **The payment page is the only outside script** the website allows, and only from Razorpay's addresses.

## Rules the database enforces

| Requirement | How |
|---|---|
| No overselling, online or at the till | One `inventory` row for both, with a check that reserved stock never exceeds stock on hand |
| No duplicate orders or bills | Unique `idempotency_key` per customer, and per cashier |
| Two partners cannot hold one delivery | Unique index allowing one offered or accepted assignment per order |
| Slots are not overbooked | Check on `delivery_slot_bookings` |
| A payment webhook counts once | Unique provider and event id |
| Never above MRP | Check on `product_variants` |
| History cannot be rewritten | Triggers refuse updates and deletes on the audit, stock, order status and loyalty tables |

Two choices worth knowing:

- **Prices include GST**, as MRP does in India. `tax_total` is the part of the price that is tax, not an addition to it.
- **Tables carry a `store_id`** where a second branch would need it. One store works without any extra effort.

`CANCELLED` was added to the specified order statuses, because orders can be cancelled or rejected. The 55 tables are the
33 in the specification plus the join, line-item and support tables they need. See [database.md](database.md).

## API conventions

- Paths start with `/api/v1`. Times are UTC. Phone numbers are in the form `+919876543210`.
- Errors use `application/problem+json`. Clients should branch on `code`, never on the text.
- Every response has an `X-Request-Id`, which also appears in the logs and the audit trail.
- Lists return `items`, `page`, `size`, `totalItems` and `totalPages`, at most 100 items a page.

## Running in production

The image runs on AWS (ECS Fargate, RDS, ElastiCache, S3) or Azure (Container Apps, Database for PostgreSQL, Cache for
Redis, Blob Storage). Phase 7 delivers the definitions, HTTPS, backups and dashboards. Already in place:

- Set `SPRING_PROFILES_ACTIVE=prod` for JSON logs, hidden API docs, and a refusal to start with development SMS.
- Set `FORWARD_HEADERS_STRATEGY=native` behind a load balancer, so rate limits see real addresses.
- Port 8081 serves health and Prometheus metrics without a login. Keep it on the private network.
- On Azure, allow the `pg_trgm` extension before the first start.
