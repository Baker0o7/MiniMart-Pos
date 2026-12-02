# Multi-branch design (plan only, nothing built)

Status: proposal for the shop owner to decide on. No code exists for this yet.
Goal: one owner, two or more shops, each shop still selling with no internet, and the owner able to see every branch and move stock between them.

## 1. What the app does today

* **One shop per database.** Every phone has its own encrypted Room database (v26). Nothing in it says which shop a row belongs to.
* **Tills and a main device (LAN sync).** A till queues its sales, refunds and voids in `sync_log` and pushes them to the shop's main device over Wi-Fi (`SyncEnqueuer`, `SyncClient`, `SyncServer`, `SyncApplier`). Bodies are AES-GCM encrypted and HMAC signed with a pairing secret. A sale is matched by `receiptNumber` plus `createdAt`, not by its database id, because ids are local counters (`autoGenerate`).
* **No cloud database.** Firebase is used only for crash reports and Google sign-in, and `google-services.json` is not in the repo. LAN sync cannot reach a shop in another town.
* **Stock** is one number per product, changed only through recorded movements (triggers since DB v24), so a count can be explained.
* **Reports** (profit by day/shift, cash flow, cashier report, supplier balances) read one database.

So "multi-branch" really means three new things: a **branch identity** on the data, a **way for branches to see each other**, and **rules for stock that moves between them**.

## 2. Decisions the owner has to make

| # | Question | Why it matters |
|---|----------|----------------|
| 1 | How do branches talk to each other when they are in different places? | Decides cost, accounts and whether it works offline. See section 3. |
| 2 | Is the product list shared (same barcodes and names) with prices that may differ per branch, or does each branch keep its own list? | A shared list needs a way to push changes; separate lists are simple but duplicate work. |
| 3 | Who may see whose numbers? | Owner sees all; a branch manager sees only their branch. |
| 4 | Do branches transfer stock to each other? | Needs the transfer flow in section 5; skip it if they never do. |
| 5 | Same currency and VAT rate everywhere? | Assumed yes. Different rates per branch would need a per-branch setting (small) and care in consolidated profit. |

## 3. How branches connect: three options

**A. Daily summary files (no cloud, no new accounts).** Each branch's main device exports a small signed file of its totals per day (sales, discounts, returns, VAT, cost of goods, expenses, cash variance, stock value). The owner imports them on their own phone (share sheet, WhatsApp, email), and sees a consolidated report. Works offline, costs nothing, reuses the CSV and share code already in the app. Not live: the owner sees yesterday, not this minute.

**B. Cloud relay (automatic, near-live).** Each branch main device uploads encrypted summaries and transfer messages to a cloud bucket or small database; the owner's phone downloads them. Needs a cloud account, a `google-services.json` or similar, and monthly cost attention. Supabase free projects pause when idle, which can silently stop the flow; Firebase needs the project file added and Storage turned on. Owner-sign-in exists (`OwnerAuth`) and could identify the owner.

**C. One shared database in the cloud.** Every till talks to a hosted database. This gives live everything but breaks the offline-first rule (a till with no internet cannot sell safely) and means a rewrite of the data layer. Not recommended.

**Recommendation:** build A first, because it delivers the owner's main need (see every branch's profit and stock) with no new infrastructure, and design the summary format so B can later carry the same files automatically.

## 4. Data model

Add one table and one column on the tables that matter.

```
branches(id TEXT PRIMARY KEY /* UUID */, name TEXT, code TEXT /* "NB", used in receipt numbers */,
         isHome INTEGER, createdAt INTEGER)
```

* `branchId TEXT` on `sales`, `expenses`, `shifts`, `stock_movements`, `stock_takes`, `loss_records`, `supplier_payments`, `purchase_orders`. Existing rows get the home branch in the migration (v27, with a `Migration26To27Test` and a schema golden file `v27.sql`).
* **Receipt numbers** get the branch code in front ("NB-000123") so two branches can never produce the same number. The sale's identity becomes (branchId, receiptNumber, createdAt).
* **Users** get an optional `branchId`; an owner has none (sees all), a manager or cashier is tied to one. This reuses `RoleManager`.
* **Products:** keep one row per barcode per database. If the list is shared (decision 2), add `catalogVersion` and a per-branch price override table so a price change travels as a small message and is audited.

## 5. Moving stock between branches

A transfer is two linked movements, never one edit of a count:

1. Branch A creates a transfer (product, quantity, destination). Stock at A drops now with reason `TRANSFER_OUT`, and the transfer is **in transit**. FIFO cost batches are consumed the same way a sale consumes them, so cost of goods stays right.
2. Branch B receives it and confirms the count that actually arrived. B adds stock with reason `TRANSFER_IN` at A's unit cost. Any difference is recorded as a loss at B with the transfer as its explanation.
3. In transit and unconfirmed transfers show on both phones and on the owner report, so stock never just disappears.

This reuses `stock_movements`, the reconciliation rules and the FIFO batches already built. With option A the transfer record travels as a signed file like the summaries; with option B it travels automatically.

## 6. Reports

* **Per branch:** everything already built, filtered by `branchId` (profit by day and shift, cashier report, cash flow, supplier balances).
* **Consolidated (owner):** the sum of branch buckets from the existing `ProfitBreakdown` and `MoneyReports`, built from the imported summaries, with a column per branch and a total. Money stays in whole cents (`Money`), so totals add exactly.
* **Comparison:** margin, discounts and cash variance side by side, so a branch that gives too many discounts stands out.

## 7. Security rules (carry over from the existing app)

* Anything that arrives from another branch is **untrusted**: validate with a new `BranchSummaryPayloads` the way `SyncPayloads` and `MpesaWebhook.sanitize` do, check the version, cap sizes, reject duplicates by (branchId, day).
* Summaries and transfer files are encrypted and signed with a per-branch secret kept in `@SecurePrefs`, never in plain files or logs. Do not widen `file_paths.xml`; exports go in the existing `archives/exports` folder.
* A summary for a day is replaced only by a newer one for the same day (a version number), and every import is written to the activity log.
* Only the owner can import, approve a transfer shortfall or see other branches.

## 8. Phases

| Phase | What ships | Needs |
|-------|-----------|-------|
| 0 | `branches` table, `branchId` columns, branch-coded receipt numbers, migration v27 with tests. App behaves exactly as before for a one-shop owner. | Nothing from the owner |
| 1 | Branch summary export (main device) and import (owner phone); consolidated and comparison reports. | Decision 1 = option A |
| 2 | Stock transfers with in-transit and confirm, by signed file. | Decision 4 = yes |
| 3 | Automatic carrying of summaries and transfers over the internet (option B). | Cloud account and `google-services.json` or equivalent |
| 4 | Shared product list with per-branch prices. | Decision 2 = shared |

Each phase is released on its own and works without the later ones.

## 9. Tests to write alongside

* Migration 26 to 27 keeps every existing row and assigns the home branch; schema golden file matches.
* Receipt numbers never collide across two branch codes.
* Consolidated totals equal the sum of branches to the cent, including returns on a later day.
* A tampered, truncated, duplicated or older-version summary is rejected and logged.
* A transfer conserves stock: out at A plus in at B plus recorded loss equals zero, and cost of goods matches the FIFO batches.

## 10. Not covered

Per-branch tax rates, branch-level price lists for customers on credit, and live inventory lookup across branches (needs option B or C) are left for later. This plan has not been run on any phone, and none of it is built.
