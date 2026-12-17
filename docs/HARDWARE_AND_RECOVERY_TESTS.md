# Hardware and recovery test plan

CI proves the software rules. It cannot prove anything about real printers, scanners, scales, drawers or phones.
This is the checklist to run by hand, on real devices, before a release goes to a shop. Tick each line and note the
phone model, Android version and app version.

## What CI already covers (no need to repeat by hand)
* Upgrades: every saved database version (v20 to now) upgrades to the current schema (`SchemaGoldenTest`), and the
  migration chain has no gaps back to v8 (`MigrationChainTest`). Versions 8 to 19 are only checked for gaps, not with data.
* Backups: encrypt/decrypt round trip, wrong passphrase, tampering, a copy cut off at any point (never accepted),
  a 64 MB database, free-space rules (`BackupCryptoTest`, `StorageGuardTest`).
* Restore on a device: damaged file refused, live data untouched, passphrase needed (`BackupRestoreInstrumentedTest`,
  runs on an emulator in CI).

## A. Data safety (real phone)
Use a copy of real shop data, never the only copy.
1. **Upgrade from the oldest phone you still support.** Install the oldest release in use, make 20+ sales, update to
   the new APK over it. Sales, stock, customers, M-Pesa payments and Accounting all still there. Totals unchanged.
2. **Large database.** Load or generate about 50,000 sales (or the biggest shop you have). Make a backup, note the
   time, restore it. Counts match ("Look inside this backup" shows them). The app must not freeze or close.
3. **Interrupted backup.** Start a manual backup and switch airplane mode on and off / pull the battery or force-stop
   the app in the middle. Reopen: the app works, no half file is listed as a good backup, a new backup succeeds.
4. **Low storage.** Fill the phone until under 50 MB free. Try a backup: expect the plain "not enough free space"
   message, nothing changed. Try a sale: it must still work. Free space again, backup succeeds.
5. **Uninstall and reinstall.** Make a passphrase backup and copy the .mmbak OFF the phone (cloud, USB, another
   phone). Uninstall. Reinstall. Restore with the passphrase. Everything returns. Automatic backups live inside the
   app and are deleted by uninstall, so only the copy taken off the phone counts.
6. **Another Android phone.** Restore that .mmbak on a different model and a different Android version. Sales, stock
   and accounts return. M-Pesa sender phone numbers may show as hidden: they are locked to the first phone by design.

## B. Hardware (real devices, real shop)
For each, record model and result. A bug here is usually the device, not the app, so note the exact model.

| Item | What to try | Pass when |
|---|---|---|
| 58 mm thermal printer | Print a receipt with 5 items, a long item name, a refund receipt, the end-of-day report | Nothing cut off or wrapped badly; numbers aligned; paper cuts or feeds enough |
| 80 mm thermal printer | Same set, plus the logo if set | Uses the full width; same checks |
| Printer link | Turn Bluetooth off mid-print, move out of range, power-cycle the printer | App says what happened in plain words; sale is still saved; reprint works |
| Bluetooth barcode scanner | Pair, scan 20 barcodes quickly, scan a pack barcode and a weighed item barcode | Each scan adds once; no doubles; works with the screen on the sale page |
| USB OTG scanner | Plug in via OTG cable, scan 20 barcodes, unplug and replug | Same as above; unplugging does not crash the app |
| Cash drawer | Cash sale, card or M-Pesa sale, "no sale" open, drawer closed by hand | Opens on cash sales only (as set), never on M-Pesa; staff-only open is respected |
| Weighing scale | Weigh 0.2 kg, 1.5 kg, 12 kg items; remove the item; unplug scale | Weight matches the scale display; settles before it adds; no stale weight after removal |
| Phone, small and old | Smallest and oldest phone you support, large font setting on | Buttons reachable, text not cut off, no slow screens |
| Tablet | Landscape and portrait, customer display if used | Layout uses the space; nothing stretched |

## D. Two or three phones on the shop network (real phones)

The main phone is the only source of truth for stock and accounts. Use one main phone and one or two tills. Write each result in the log below.

1. Main phone switched off or Wi-Fi off: a till keeps selling and shows its sales as waiting. Switch the main phone back on: the waiting sales arrive once each, none twice.
2. A till loses Wi-Fi in the middle of a sale: the sale either completes on that till or is not made; no half sale on either phone.
3. Two tills sell the last 2 units of one product at the same moment: stock on the main phone never shows below zero, and the second sale is flagged, not lost.
4. Tap Sync on a till several times quickly: the main phone shows each sale once.
5. Refund a sale from a till: stock and the ledger on the main phone change once.
6. Restart the main phone during a sync: after it opens, sync again and compare sale counts and stock on all phones.
7. Set one phone's clock 10 minutes wrong: sales still arrive and keep their own times; reports on the main phone are in the right day.
8. After every step, on the main phone: Reports > Accounting should show no check that is out of balance.

## E. Assistant memory on a 6 GB phone (real phone)

1. Install a build, add the model file, close all other apps and note the free memory on the assistant screen.
2. Ask five different questions. After each answer the card says how much memory the app used while writing it ("used up to N MB"). Write the highest figure down.
3. Repeat with five other apps open (browser, camera, maps). The assistant should refuse politely with "close other apps" instead of the app being closed by the phone.
4. After the last answer, leave the screen and check the app's memory in Settings > Developer options > Running services: it should drop back to normal within a few seconds.
5. Pass: no crash, the highest figure stays well under the phone's free memory, and the till and sales still work while the assistant is thinking.

## F. Keep one encrypted backup outside the phone

A backup that lives only on the phone is lost with the phone. Every week, send the encrypted backup file to somewhere else (a second phone, a computer, or cloud storage you trust) and keep the backup password separate from the file. Once a month, restore the off-phone copy on a different phone to prove that it works.

## C. After every test
Write the result at the bottom of this file (date, device, version, pass or fail, notes). A failure that loses or
mis-states money or stock stops the release.

## Results log
| Date | Device / Android | App version | Test | Result | Notes |
|---|---|---|---|---|---|
