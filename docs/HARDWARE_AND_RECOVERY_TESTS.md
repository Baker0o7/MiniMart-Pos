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

## C. After every test
Write the result at the bottom of this file (date, device, version, pass or fail, notes). A failure that loses or
mis-states money or stock stops the release.

## Results log
| Date | Device / Android | App version | Test | Result | Notes |
|---|---|---|---|---|---|
