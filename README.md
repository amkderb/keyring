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
