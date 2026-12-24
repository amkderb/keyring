# Keyring

An offline password vault for Android: PIN + fingerprint unlock, everything encrypted on the phone with AES-256-GCM, autofill that always asks before filling, a strong password generator and strength checker, a password health dashboard, live 2FA codes, encrypted backup export/import, CSV and Bitwarden JSON import and a redacted share for Pally. No account, no cloud, no Google Play services.

- Package: com.ace.keyring
- Kotlin + Jetpack Compose Material3, minSdk 26, targetSdk 35
- Look: dark ink navy, emerald + gold accents, serif bold headers, custom key emblem
- Storage: `vault.enc` in the app's private files. Vault key wrapped by an Android Keystore AES-256 key; a PIN-derived (PBKDF2-HMAC-SHA256) verifier guards the PIN; recovery code kept only as a PBKDF2 hash.
- Autofill: `KeyringAutofillService` collects the login fields, then opens `AutofillAuthActivity` which asks "Fill this login in <app>?" and lists matching logins before returning the dataset.
- Builds: GitHub Actions `Build APK` publishes signed APKs to release `latest`; `Gauntlet` runs emulator UI tests.

## Version 1.2 (versionCode 3)

Gap pass on 1.1:

- 2FA codes: every item with a 2FA secret shows a live 6-digit TOTP code, an offline RFC 6238 generator (base32 secret or a whole `otpauth://` link), a 30 s countdown ring and one-tap copy. Logins gained their own "2FA secret / key" field, so a login and its code live together.
- Vault sorting and tags: sort by A-Z, newest, last updated or by type, and filter by any tag that already exists in the vault.
- Duplicate an item from its detail screen (same fields and tags, fresh id, no history).
- Plain CSV export of every item (clearly marked as not encrypted) with share and save.
- "Save to Downloads": copies the encrypted backup or the CSV into `Downloads/Keyring` through MediaStore so it survives clearing app data.
- Bitwarden JSON import: the unencrypted `.json` vault export, login items only.
- The vault locks the moment the screen turns off, whatever the auto-lock delay is set to.


## Version 1.3 (versionCode 4)

Gap pass on 1.2:

- Trash / recycle bin: deleting an item moves it to Trash instead of removing it. More -> TRASH lists everything in the bin with RESTORE and DELETE FOREVER, plus EMPTY TRASH (with a confirm). Trashed items are hidden from the vault, password health, 2FA codes, CSV export and the redacted share, and anything left in Trash for 30 days is cleared automatically on the next unlock.
- 2FA upgrades: a whole `otpauth://` link is now read for its settings: 8-digit (or 7-digit) codes, SHA-1 / SHA-256 / SHA-512, a custom period (10-120 s) and counter-based HOTP keys (a NEXT CODE button steps the counter, kept per item). Plain base32 secrets keep working as 6-digit 30 s codes. The 2FA card shows the digits, algorithm and period it is using.
- Encrypted single-item share: SHARE ENCRYPTED on any item locks just that item into a `KEYRING-SHARE-1:` text block with a passphrase you type (PBKDF2 + AES-256-GCM; the passphrase is never inside the text), ready to copy or share. The backup screen gained an "Encrypted item text" import that adds the item when the passphrase is right.
- Screenshot blocking is now a switch (BLOCK SCREENSHOTS, on by default) instead of always on.
- PIN pad shuffle: an optional SHUFFLE PIN PAD setting puts the digits in a fresh random order every time the pad opens (off by default).
- Auto-lock gained a 15 SEC option.
- Animations: tab switches cross-fade.


## Version 1.4 (versionCode 5)

Gap pass on 1.3:

- Custom fields: any item can take your own name/value pairs with "+ ADD CUSTOM FIELD" in the editor (for an extra PIN, a recovery email, a note about the card). Each custom field can be flipped between SECRET (masked) and plain text, renamed or removed, and it shows on the item screen like the built-in fields.
- Sort by strength: a STRENGTH sort chip on the vault lists the weakest passwords first (items with no password stay at the bottom).
- Expiry watch: cards, IDs and passports with a saved expiry date (MM/YY, MM/YYYY, YYYY-MM-DD or DD/MM/YYYY) are checked. Anything expired or within 60 days shows under EXPIRING SOON on the Health tab with how many days are left, and the item screen shows an EXPIRY card too.
- Weak password fix: every WEAK PASSWORDS row has a NEW PASSWORD button that swaps in a fresh 20-character password, keeps the old one in history, copies the new one (clears in 30s) and says so.
- Encrypted photo attachment: PHOTO ATTACHMENT on an item lets you attach a photo of the card, ID or passport. The picture is scaled down, encrypted with the vault key and kept as its own file on the phone; it shows on the item screen and can be replaced or removed. Duplicating an item copies its photo, and deleting an item forever deletes its photo.
- Last backup line: the backup screen says when the last encrypted backup was made (or "never"), so it is easy to see if a backup is overdue.
