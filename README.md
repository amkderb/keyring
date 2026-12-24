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
