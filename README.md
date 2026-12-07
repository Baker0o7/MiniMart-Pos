<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="110" alt="MiniMart POS" style="border-radius: 24px"/>

# 🛒 MiniMart POS

**Fast · Offline · Secure Android Point-of-Sale for Kenyan mini-markets**

Built with Kotlin + Jetpack Compose 🇰🇪

[![Release](https://img.shields.io/github/v/release/Baker0o7/MiniMart-Pos?color=00897B&label=Download%20APK&style=for-the-badge)](https://github.com/Baker0o7/MiniMart-Pos/releases/latest)
[![Build](https://img.shields.io/github/actions/workflow/status/Baker0o7/MiniMart-Pos/release.yml?label=Build&color=00897B&style=for-the-badge)](https://github.com/Baker0o7/MiniMart-Pos/actions)
[![Android](https://img.shields.io/badge/Android-8.0%2B-00897B?style=for-the-badge)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?style=for-the-badge)](https://kotlinlang.org)
[![Room DB](https://img.shields.io/badge/Room-v32-00897B?style=for-the-badge)](https://developer.android.com/jetpack/androidx/releases/room)
[![Tests](https://img.shields.io/badge/Unit%20Tests-JUnit4-00897B?style=for-the-badge)](https://junit.org/junit4/)
[![License](https://img.shields.io/badge/License-Apache%202.0-00897B?style=for-the-badge)](LICENSE)

</div>

---

## 📱 Screenshots

| Login | Dashboard | New Sale |
|:-----:|:---------:|:--------:|
| ![Login](screenshots/login.jpg) | ![Dashboard](screenshots/dashboard.jpg) | ![New Sale](screenshots/new_sale.jpg) |

| Checkout | Credit Payment | Customer Search |
|:--------:|:-------------:|:---------------:|
| ![Checkout](screenshots/checkout.jpg) | ![Credit](screenshots/checkout_credit.jpg) | ![Customer](screenshots/customer_search.jpg) |

---

## ✨ Features

### 🛍️ New Sale
- Camera barcode scanner (ML Kit — EAN-13, UPC, QR, Code-128, Code-39, Data Matrix)
- Bluetooth / USB HID barcode scanner support
- **Weighing scale support (PLU)** — decodes variable-weight EAN-13 barcodes,
  auto-calculates price from weight × price/kg, weight persisted in sale records
  and correctly shown (not "×1") on both the in-app and shareable PDF receipt
- **Continuous scan mode** with animated laser overlay, corner brackets,
  green flash confirmation, and live scan counter badge
- Keyboard "Next" navigation flows through every field in the Add Product form
- Product search by name or barcode with live dropdown — results show stock, and out-of-stock items are flagged
- Cart with quantity stepper, **tap the quantity to type it** (e.g. 24 bottles), per-item discounts
- **Weighed items always ask for the weight** — scanning or tapping a PLU product opens a weight dialog
  with a live price, instead of silently adding one unit
- Inline success / error banner for scans and cart actions
- **Unknown barcode?** Owners and managers are offered "Add product" with the barcode pre-filled; saving puts it straight into the sale
- **Flash toggle** on the camera scanner for dim shops (shown only when the phone has a flash)
- **Inclusive VAT** — tax extracted from price, not added on top
- **Cent-exact totals** — the checkout subtotal/discount/total math runs on an
  internal `Money` value class (Long cents) rather than raw `Double`, avoiding
  the floating-point rounding drift that repeated addition across many cart
  lines can otherwise produce
- **Cart badge** on bottom nav shows pending item count when navigating away
- Guarded against double-tap: rapid double-tapping "Complete Sale" can't create
  two sales from one transaction
- **Atomic sales** — the sale, stock deduction and any customer credit are one
  database transaction; a sale that can't be fully recorded (e.g. not enough
  stock) is rolled back instead of leaving a half-written record
- Confirmation before clearing the cart

### 💳 Checkout & Payments
- **Cash** — one-tap "Exact" plus quick-amount buttons, real change calculation; money fields only accept digits and one decimal point
- **M-Pesa** — ref number field
- **Credit** — customer wallet or buy-on-account (negative balance allowed)
- **M-Pesa STK push (Daraja)** — amounts are rounded up to whole shillings and
  payment status is confirmed by polling; network calls run off the main thread, and the
  sale can't be completed while a prompt is still pending (no double charge)
- **Split payment** — combine credit + cash in one transaction (credit is capped
  at the balance and sale total; change is never counted as till cash), with proper
  error feedback if it fails (shown as an on-screen banner, not silently dropped)
- Customer selector with search + contacts import — debtors (customers who
  owe money) are clearly flagged in red, not shown the same as a zero balance;
  "Save & Select" adds a new customer and selects them in one step (an existing
  phone number reuses that customer instead of creating a duplicate)
- Cash drawer auto-opens on cash payment (configurable)
- Haptic feedback confirms every completed sale
- All money displays respect the app's configurable currency setting
  (no screen is hardcoded to "KES")

### 👤 Customer Credit System
- Register customers with name, phone, email
- **Credit wallet** — deposits, deductions on purchases
- **Buy on account** — negative balance allowed
- Full transaction history per customer
- Deleting a customer asks for confirmation (it also deletes their credit history)
- Refunding or voiding a credit sale automatically returns the credit used
- **Credit Ledger** — all non-zero balances at a glance
  - 🔴 Debtors (negative, owe money) shown first with "OWES [currency] X" in red
  - 🟢 Wallet balances shown in green
  - Two summary stats: "Owed to Shop" + "Wallet Credit"

### 🛡️ Accountability & Recovery
- **Activity log (owner):** every sign-in, sale, discount, void and refund (a written reason is now required), price/cost change, stock adjustment, product add/delete, no-sale drawer opening, shift open/close (with cash variance) and backup is recorded with who did it. Each line is chained to the one before by a hash, so an edited or removed line is detected and the screen says where. Deleting only the newest lines cannot be detected on the phone itself.
- **Sync visibility:** Settings → Sync shows when the till last synced and how many sales are waiting. Sales the main device refused are shown in red with a **Retry refused sales** button, so a refused sale can no longer sit unnoticed on one phone.
- **M-Pesa verification:** under the code field the till says whether the code is verified (a payment of at least the amount arrived on this phone), short-paid, already used on another sale, not received yet, or badly formed. Turn on **Require a verified code** on the M-Pesa payments screen to refuse unverified M-Pesa sales (STK-push confirmed payments are exempt). The payments list shows which received payments are matched to a sale and which are not.
- **Smart restocking:** an item is due for reorder when stock would run out before a delivery could arrive (3 days) plus a 2-day buffer, based on its recent sales rate. The suggested quantity covers lead time plus 14 days, never less than the product's reorder quantity, with an estimated cost per item and per supplier in the shared list.
- **Batch (FIFO) costing:** each delivery (purchase order, opening stock, stock added) is kept as a cost layer. A sale takes its cost from the oldest layers first, and a void or refund puts the stock back into the same layers. Profit reports use that real cost; stock that predates layers is costed at the product's cost price. Layers are not created retroactively for existing stock.
- **Data check:** Settings → Backup has **Check data**, and the nightly backup runs it too. It looks for sale totals that disagree with their lines, negative stock, customer balances that differ from the credit ledger, one M-Pesa code used on two sales, and damaged cost layers. It only reads; problems are listed and written to the activity log.
- **Roles enforced behind the screens:** voiding/refunding needs manager or owner, editing prices and adjusting stock needs manager or owner, deleting products needs the owner. A refused attempt is written to the activity log.
- **Automatic backups:** about once a day the shop database is copied, opened and checked (integrity check plus required tables); a copy that fails the check is discarded. The newest 7 are kept, manual backups are never deleted, and manual backups are checked too. Owners and managers see a warning on Home when there has been no good backup for 3 days or the last one failed.
- **Hands-free sync:** a paired till syncs every 15 minutes and shortly after each sale or refund, retrying with growing delays when the main device is out of reach. Sales stay queued on the till meanwhile, and sync runs never overlap.

### 🌐 Multi-Device LAN Sync
- No internet, no cloud — pure local WiFi sync
- **Pairing code authentication** — code shown on server device (16 digits on new installs),
  required on client device, compared in constant time (not vulnerable to a
  timing side-channel), and **rate-limited** (5 failed attempts locks out
  further guesses for 30s — a 1,000,000-combination code can't be brute-forced
  at LAN speed)
- **Pairing secrets encrypted at rest** — both this device's own code and any
  remembered peer code are stored encrypted with AES-256-GCM using a key held
  in the Android Keystore, not plaintext
- **Real replication, main-device model** — one device is the *main device*
  (acts as server). Each till sends the sales, refunds and voids it made to the
  main device, which validates and applies them (stock, customer credit), then
  the till downloads the main device's products, stock and customer balances.
  Every device ends up with the same stock and balances. Products and prices are
  managed on the main device (a till's own edits are overwritten); sales made
  before a till was paired are not sent.
- **Exactly-once** — each change is applied together with its "received" marker
  in one database transaction, so a retry (dropped connection, double-tapping
  "Sync Now") can't sell the same goods twice. A sale the main device refuses is
  rolled back, reported on the till, and quarantined (not retried forever)
- Requests are signed (HMAC-SHA256 over time, path and body) so the pairing code never crosses the network and a captured request cannot be altered or replayed; both phones need the same app version and a roughly correct clock. Request and reply bodies are also encrypted (AES-256-GCM, key derived from the pairing code), so someone on the same Wi-Fi cannot read sales, customers or balances. Use the 16-digit code (Settings → Sync → "Upgrade to a stronger code" on older installs): a short code can still be guessed offline from captured traffic.
- Server device: toggle "Act as Sync Server", share the displayed code
- Till: enter the main device's IP + pairing code → Sync Now
- **Payment validation** — see Security: every sale is re-checked in the data
  layer, including sales arriving from another till

### 🗃️ Cash Drawer
- ESC/POS kick via thermal printer RJ11 port
- Direct Bluetooth cash drawer support
- Auto-opens on cash payment (toggle) · Test button in Settings

### 📦 Inventory & Products
- **Stock Insights** (Home tile, or **Insights** on the Inventory screen; managers/owners only):
  stock value at cost and retail with potential profit, a **Reorder** list (low or running out within a week,
  with a suggested quantity for ~2 weeks of cover, shareable by supplier as text), **Dead stock** (in stock but
  unsold for 30+ days, with the money tied up), **Fast movers** and stock value by category
- **Inventory screen**: summary tiles (items listed, low stock, stock value at cost), a Low stock filter,
  stock pills, and a stock-adjust dialog that previews the new level, accepts kg for weighed products and
  blocks removing more than you have
- Filter chips by category plus **Low stock**; colour-coded stock pills (in stock / low / out)
- Tap a product to edit it (cashiers get a read-only view); the add/edit form covers price, cost, stock,
  category chips, SKU, unit, VAT %, low-stock threshold, PLU, expiry date picker and a live margin hint
- Supplier info + reorder quantity · Batch number + expiry date
- Color-coded expiry urgency badges · Low-stock background alerts (WorkManager)
- Stock adjustments with reason log
- **PLU / Weighing scale toggle** per product (PLU code + price/kg)
- **Weighed products are stocked in kilograms** — sales deduct the actual weight,
  refunds/voids put it back, and the stock field is entered and shown in kg
- Duplicate barcodes **and duplicate PLU codes** are rejected with a clear message instead of overwriting
  another product; save/adjust errors are shown on screen
- Negative price/stock can't be saved (validated at both the UI and repository layer)

### 🚚 Suppliers & Purchase Orders
- **Purchasing** (Home tile; managers/owners only): suppliers with phone/email/address/notes, tap-to-call, and one-tap import of suppliers already typed into your products.
- **Purchase orders**: draft → sent → partly/fully received, or cancelled. Add items by search, or **Add low stock** (prefers that supplier's own products). Weighed items are ordered in kg.
- **Receive goods** (full or partial): adds to stock and can update each product's cost price. **Close short** finishes a partly delivered order.
- **Supplier payments**: record what you've paid per order; the app shows what you still owe each supplier.
- **Share** an order as text (WhatsApp, SMS, email).
- **Supplier prices**: what each supplier charged per product over time, with price rises and the cheapest supplier. While you type a unit cost on an order line, the app shows what you last paid this supplier, warns about a rise (with the percentage) and tells you when another supplier charged less.
- **Supplier report card**: orders sent, average days to deliver, the share of the ordered quantity that actually arrived, and how many times prices went up, worked out from your own orders.

### 🧾 Shift Close, Z-Reports & Drawer
- **Blind close** (on by default; Settings → Shift close & display): the cashier counts the drawer without seeing the expected amount. The over/short figure is shown only to managers and owners.
- **Z-report** at the end of every shift: sales by payment type, discounts, voids, refunds, credit sales, float, counted cash, expected cash and variance, no-sale drawer opens, signature lines. **Print** on the thermal printer or **Share** as text. Past shifts can be reprinted from Shift History.
- **Cash drawer**: kicks on cash sales, **Open drawer (no sale)** on the shift screen (counted on the Z-report), **Open drawer to count** during close, and a selectable kick pin (2 or 5).

### 📺 Customer-Facing Display
- Live cart with big total, discount and a "Thank you / your change" screen after each sale.
- **Customer tile** on Home shows it full-screen on this device; or enable **second screen** in Settings to mirror it on an attached HDMI / dual-screen POS display.

### 🏷️ Barcode Label Printing
- **Labels** tile (managers/owners): search products, pick copies, optionally print the price, or add all low-stock items. Prints EAN-13 or Code 128 labels on the connected thermal printer.

### 🖐️ Faster at the till
- **Usual row** under the search box: pinned favourites first (switch on *Pin to the sale screen* in the product form), then the last 30 days' best sellers, one tap to add.
- **Tablet layout**: at 720dp wide or more the sale screen splits into search on the left and the sale on the right.
- **Simple cashier home** (on by default, Settings → Appearance): cashiers see only the buttons they need at the till. Owners and managers see everything.
- Touch targets are at least 48dp and icon-only buttons have spoken labels.

### 🏠 Home & Settings
- Home shows the signed-in user's initial and today's date, a real vs-yesterday trend (hidden when there was
  no sale yesterday), and low-stock / expiry alerts right under the stats
- Settings sections collapse (with a one-line status when closed), save buttons confirm with "✓ Saved" and only
  enable when something changed, M-Pesa numbers accept digits only, and backups list their date and size

### 📲 M-Pesa Payment Tracking (SMS)
- Optional, off by default: a manager turns it on in the **M-Pesa** tile on Home and grants SMS permission
- Reads incoming M-Pesa confirmations (personal, Till and Paybill wording) and logs sender name, phone, amount,
  transaction code and time; a repeated text is stored once (unique code)
- Today / week / month / year totals and a payment list per period
- **Verify a payment**: type the code from a customer's message — it is confirmed only if this phone received it
  from the MPESA sender ID. Texts from ordinary numbers (forwarded or typed fakes) are ignored
- This is a separate payments ledger; it does not create sales, so it never double-counts a sale rung up at the till
- **Trust levels**: a payment seen only in an SMS is labelled as such; one confirmed by Safaricom is labelled confirmed and is never downgraded. Possible duplicate payments are flagged. An optional **Safaricom-confirmed only** mode refuses SMS-only payments at the till.
- **Settlements**: record payouts from Safaricom (amount received and charges kept); the charges are booked to their own ledger account.
- **Refunds owed**: refunded or voided M-Pesa sales that have not yet been paid back are listed with the total still owed, and can be marked as sent (once only).

### 🔧 Hardware check, archiving and instant M-Pesa
- **Hardware check** (from Store health): printer, cash drawer, camera, Bluetooth, SMS, notifications, network, storage and battery, with one-tap test print and test drawer.
- **Archive old sales** (Settings, owner only): sales older than 1, 2 or 3 years are written to a compressed file you keep, checked, and only then removed, so the app stays fast. Weekly housekeeping trims delivered sync records.

### 🔐 Owner account (Sign in with Google)
Optional. Tap **Continue with Google** in *Settings > Owner account* (the first time it creates your account) to identify yourself as the owner. No sales, customers or shop data are sent anywhere, and there is no cloud database. The till works fully without an account. **Delete my account** is in the same place.

Setup (once, by the person who builds the app): create a Firebase project, enable **Authentication → Google**, and add the `google-services.json` for `com.minimart.pos` (see [docs/FIREBASE.md](docs/FIREBASE.md)).

### 📊 Reports & Analytics
- **Analytics dashboard** (Home tile; managers/owners): 7 / 30 / 90-day view with revenue (and change vs the
  previous period), sales count, average basket, gross and net profit (it warns when too few products have a
  cost price for profit to be trusted), daily/weekly revenue chart, payment-method mix, busiest hours,
  best weekdays, top products and sales by category
- Revenue vs yesterday (real % comparison, flips red when down)
- Dashboard auto-refreshes at midnight — "today" always means today
- Transaction count, average basket, top-selling items
- **Custom date range** — the "Custom" chip in Reports and Expenses opens a date-range picker
- **Reports & Expenses** use proper calendar week (Mon–Sun) and calendar month,
  not rolling 7/30-day windows
- **Expenses** are grouped by day (Today / Yesterday / date) with daily totals, show each category's share
  of spend on the P&L tab, and can be logged for today or yesterday; the signed-in user is recorded on each one
- Sales History: color-coded payment method chips (💵 Cash / 📱 M-Pesa / 🤝 Credit / 🔀 Split)
- **Share a business report as a PDF via WhatsApp** — the green share button on Reports builds an A4 report
  for the selected period (today / week / month / custom range): revenue, sales count, average basket,
  discounts, VAT, refunds/voids, sales by payment method, top sellers, expenses by category and net (sales − expenses),
  and opens WhatsApp with the PDF attached (falls back to the share sheet if WhatsApp isn't installed) — ideal for
  end-of-day reports to an accountant or partner
- **Quick Void** on COMPLETED sales from the history list (Manager+)
- **Refund / Void** from the receipt screen is limited to Owner and Manager; each
  can only be applied once, restores stock and returns any credit used

### 📒 Accounting (double-entry ledger)
- **Accounts** (managers/owners): every sale, refund, delivery, supplier payment, expense, stock loss and M-Pesa settlement is posted to an append-only double-entry ledger (cash, M-Pesa, card, receivables, stock on hand, payables, VAT, revenue, discounts, cost of goods, stock losses and one account per expense category). Nothing edits an entry; a correction is a reversing entry.
- **Trial balance, journal and checks**: totals per account for today, yesterday, 7 or 30 days, the journal of entries, and checks that compare the ledger with the rest of the app and show where a record is missing.
- **Statements tab**: an **income statement** (sales, discounts, cost of goods, gross profit, stock losses, each expense, net profit) and a **balance sheet** (what the shop owns, owes and the owner's share, including profit kept) that tells you when the two sides do not match.
- **Share for your accountant** as CSV (trial balance and journal). Spreadsheet formula characters in names and notes are defused.

### 🧮 Stock Control
- **Stock take with approval**: count by pack and loose units (a carton of 24 plus 6 loose), blind counts for staff, variance with value, and a manager approves before stock changes. Share the **count sheet** as CSV.
- **Losses**: record expired, damaged, stolen, wasted or missing stock with a reason; the ledger books it as a stock loss.
- **Reconcile**: every stock change is logged with a reason; products whose stock changed with no explanation, or where sales did not lower stock, are listed.
- **Movements**: the shop-wide stock movement ledger, newest first. Pick 7, 30 or 90 days, filter by reason, see units in and out, and share it as CSV.
- **Units of measure**: products can be sold in singles and bought in packs; stock stays in the main unit.
- **Limits**: a low-stock alert and an optional **maximum stock** per product; suggested order quantities never go above the maximum.
- **Expiry**: batches with expiry dates are sold **earliest expiry first** (undated stock after dated stock). If the next unit to be sold is past its date, or expires within a week, the sale screen warns the cashier; the item is still added, in case a date was typed wrongly.

### 👥 Role-Based Access Control

| Permission | Owner | Manager | Cashier |
|---|:---:|:---:|:---:|
| Process sales | ✅ | ✅ | ✅ |
| Apply discounts | ✅ | ✅ | ❌ |
| View reports | ✅ | ✅ | ❌ |
| Edit products | ✅ | ✅ | ❌ |
| Void sales | ✅ | ✅ | ❌ |
| Multi-device sync | ✅ | ✅ | ❌ |
| User management | ✅ | ❌ | ❌ |

Every route above is enforced by a route-level `AccessGuard` that bounces
unauthorized users, even on direct navigation. Cannot remove the last active
Owner account (permanent lockout protection).

### 🔐 Security
- **Payments validated below the UI** — before a sale is saved (and when one
  syncs in from another till) the data layer re-checks that line totals match
  price × quantity, the total matches the lines and discounts, the cash or
  M-Pesa amount covers the bill, change is right, credit and split sales have a
  customer, and an M-Pesa reference is well formed, not already used by a live
  sale, and (when the SMS tracker saw that payment) was for at least the amount due
- **PIN required after the app restarts** — a signed-in session no longer survives the app being killed or the
  phone rebooting; removed accounts lose their session immediately
- **Escalating PIN lockout** — after 3 wrong PINs the lock lasts 30s, then 1m, 2m, 4m … up to 15 min, and resets
  on a correct PIN (persisted, so force-closing doesn't reset it)
- **User management is enforced in code, not just hidden** — only an Owner can add or remove users or reset
  another user's PIN, and new PINs must be 4–12 digits and not `1234`
- **Argon2id PIN hashing** (t=3, m=64MB, p=4), auto-upgrades legacy SHA-256 on
  login, constant-time comparison on both paths; hashing runs off the main thread
  and new users always get Argon2id
- **Default PIN must be changed** — signing in with the factory `1234` PIN shows a
  non-dismissable "Set a new PIN" dialog
- **Biometric login** — bound to one explicitly opted-in user per device
  (Settings → Account). Any fingerprint on the device cannot authenticate as
  an arbitrary username.
- **Persisted 3-strike lockout** — survives force-close, task-kill, and device
  reboot
- **15-minute inactivity auto-logout** — any touch or scanner key resets the timer, and the
  timeout returns to the PIN screen (it used to sign out in state only)
- **Persistent, thread-safe audit log** at `files/audit.log` covering logins,
  logouts, biometric sign-ins, completed sales, discounts, credit usage, and user
  creation / removal / PIN resets
- **Sync pairing secrets** — rate-limited, constant-time compared, and
  encrypted at rest (see Multi-Device Sync above)
- **At-rest database protection**: the database is encrypted with SQLCipher, on top of
  Android's File-Based Encryption.

### 💾 Backup & Data
- One-tap backup to the app's own storage (`Android/data/com.minimart.pos/files/backups/`) —
  no all-files permission required. Use **Share Latest Backup** to copy it off the
  device (app storage is cleared on uninstall). Older backups in
  `Downloads/MiniMartPOS/backups/` still appear in the restore list
- **Passphrase required** for any backup that leaves the phone — the file is saved as an
  encrypted `.mmbak` (AES-256-GCM, PBKDF2 key), unreadable without it, so it's safe to share or upload;
  it restores on any phone. The end-of-day backup stays in the app's private storage, encrypted with the phone's key. Wrong passphrases and tampered files are rejected. (A lost passphrase can't be recovered.)
- Restores are validated first (SQLite header, schema version) and a safety copy of the
  current data is kept
- **Restore requires explicit two-step confirmation** — selecting a backup
  shows exactly what will be lost before anything is overwritten, then the
  app automatically restarts (WAL/SHM files handled correctly)
- 100% offline — Room SQLite v32, no internet required for core operation

### 🎨 UI / UX
- Deep dark teal theme — readable in bright retail lighting; status-bar and navigation icons
  stay light whichever Dark-mode setting is chosen
- Low-stock and expiry alerts ask for notification permission (Android 13+) and open Inventory when tapped,
  after sign-in, without discarding an open cart
- Dashboard header shows the signed-in role (Owner / Manager / Cashier) and store name
- Emerald "glass" login screen with a 6-box PIN field, large keypad and haptic key presses
- System-bar insets handled once, so nothing hides behind the navigation bar
- Consistent gradient top bar across all screens
- Press-scale animation on dashboard action cards
- Color-coded payment method chips throughout
- Consistent destructive-action dialogs app-wide (styled red confirm +
  bordered cancel, clear "cannot be undone" copy)
- Animated scanner overlay: pulsing border, sweeping laser, corner brackets
- Pull-to-refresh on dashboard (updates today + yesterday revenue)

---

## 🧪 Testing

Over 1,000 automated tests run on every push (see [docs/BUILD_AND_TESTS.md](docs/BUILD_AND_TESTS.md)):

| Where | Tests | Covers |
|---|---|---|
| `:core` (plain JVM) | ~630 | Money, cart and discount rules, ledger and financial statements, M-Pesa parsing, settlements and refunds, stock rules, supplier scorecard, expiry, sync payloads |
| `:data` (Robolectric) | ~225 | Room migrations (every version, schema golden files), repositories, ledger, sync apply |
| `:app` (JVM) | ~170 | View models, backup, printer and receipt output, theme contrast |
| `androidTest` (emulator, CI) | ~27 | Backup and restore, UI flows |

```bash
gradle :core:test testDebugUnitTest
```

---

## 🏗️ Tech Stack

| Layer | Technology |
|---|---|
| Language | Kotlin 2.4 |
| UI | Jetpack Compose + Material 3 |
| Architecture | MVVM · Clean Architecture · Repository |
| DI | Hilt |
| Database | Room 2.8 (SQLite v32), SQLCipher at rest |
| Money | Custom `Money` value class (Long cents) for checkout-critical math |
| PIN Security | Argon2id (argon2-kt 1.4.0) |
| Sensitive Storage | AES-256-GCM with an Android Keystore key (`KeystorePrefs`) |
| Camera | CameraX + ML Kit Barcode |
| Sync | Custom HTTP server/client over LAN WiFi, pairing-code authenticated |
| Background | WorkManager (low-stock + expiry alerts) |
| Preferences | DataStore + SharedPreferences |
| Printing | Bluetooth ESC/POS |
| Navigation | Navigation Compose |
| State | `SavedStateHandle` for process-death recovery |
| Paging | Paging 3 (Sales History loads 30 rows at a time, totals computed in SQL) |
| Architecture layers | ViewModel → use case (`domain/usecase`) → repository → DAO |
| Testing | JUnit4 (local unit tests) · GitHub Actions runs them on every push/PR and gates releases |

---

## 🚀 Getting Started

```bash
git clone https://github.com/Baker0o7/MiniMart-Pos.git
cd MiniMart-Pos
gradle assembleDebug        # needs JDK 17, the Android SDK and Gradle 9.6 (AGP 9.4)
```

Full build, test and contribution instructions are in [CONTRIBUTING.md](CONTRIBUTING.md).

**First-launch credentials**

| Field | Value |
|---|---|
| Username | `admin` |
| PIN | `1234` (you'll be asked to change it on first sign-in) |

---

## 📁 Project Structure

Gradle modules: **`:app`** (UI, DI wiring, sync, printer, M-Pesa) · **`:data`** (Room database,
DAOs, entities, repositories) · **`:core`** (Money, PluDecoder, PinHasher, UiResult).

```
data/src/main/kotlin/com/minimart/pos/                 ← :data module
├── data/
│   ├── dao/          ProductDao · SaleDao · UserDao · ExpenseDao
│   │                 ShiftDao · CustomerDao · SyncDao
│   ├── db/           AppDatabase (v32) · DatabaseCallback (seed)
│   │                 AppMigrations (every version, each with a test)
│   ├── entity/       Product · Sale · SaleItem · User · Expense
│   │                 Shift · Customer · CreditTransaction · SyncLog
│   └── repository/   (one per entity + SettingsRepository)

core/src/main/kotlin/com/minimart/pos/                 ← :core module
├── util/             Money · PluDecoder · PinHasher · UiResult
└── di/               SecurePrefs qualifier

app/src/main/kotlin/com/minimart/pos/                  ← :app module
├── di/               DatabaseModule
├── domain/usecase/   CompleteSaleUseCase · RefundSaleUseCase · VoidSaleUseCase
├── printer/          ThermalPrinter · CashDrawerManager
├── scanner/          MLKitScanner · KeyboardScanner · BluetoothScannerManager
├── sync/             SyncServer · SyncClient
├── ui/
│   ├── screen/       Compose screens (Login → Accounting) + shared dialogs
│   ├── viewmodel/    Per-screen ViewModels + SessionViewModel · SyncViewModel
│   ├── theme/        DT color tokens
│   └── NavGraph.kt   Routes + BottomNavBar (cart badge) + AccessGuard
├── util/             BackupManager · PdfReceiptGenerator · RoleManager
│                     SessionManager · AuditLogger · Extensions
└── worker/           LowStockWorker · ExpiryAlertWorker

app/src/test/kotlin/com/minimart/pos/
├── util/             MoneyTest · PluDecoderTest
└── ui/viewmodel/     CartUiStateTest
```

---

## 🚢 Releases

Releases are built by the **Build & Release** GitHub Actions workflow (run it from the
Actions tab, or push a `v*` tag). The version comes from `versionName` in
`app/build.gradle.kts`; the workflow publishes signed APKs (universal, `arm64-v8a`,
`armeabi-v7a`, `x86_64`) and an AAB to GitHub Releases. What changed in each version is in
[CHANGELOG.md](CHANGELOG.md).

---

## 🤝 Contributing, security and license

- Want to help? Read [CONTRIBUTING.md](CONTRIBUTING.md) and the [Code of Conduct](CODE_OF_CONDUCT.md).
- Found a security problem? Please follow [SECURITY.md](SECURITY.md) and do not open a public issue.
- Looking for somewhere to start? See the [roadmap and good first contributions](docs/ROADMAP.md). Need help? [SUPPORT.md](SUPPORT.md). Libraries and updates: [docs/DEPENDENCIES.md](docs/DEPENDENCIES.md).
- Working on the code (or using an AI assistant)? Start with [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and [CLAUDE.md](CLAUDE.md).
- MiniMart POS is open source under the [Apache License 2.0](LICENSE). Third-party libraries keep their own licenses.

---

<div align="center">

Built with ❤️ for Kenyan mini-markets 🇰🇪

[![Download APK](https://img.shields.io/badge/Download%20APK-00897B?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Baker0o7/MiniMart-Pos/releases/latest)

</div>
