# Keyring

An offline password vault for Android: PIN + fingerprint unlock, everything encrypted on the phone with AES-256-GCM, autofill that always asks before filling, a strong password generator and strength checker, a password health dashboard, encrypted backup export/import, CSV import and a redacted share for Pally. No account, no cloud, no Google Play services.

- Package: com.ace.keyring
- Kotlin + Jetpack Compose Material3, minSdk 26, targetSdk 35
- Look: dark ink navy, emerald + gold accents, serif bold headers, custom key emblem
- Storage: `vault.enc` in the app's private files. Vault key wrapped by an Android Keystore AES-256 key; a PIN-derived (PBKDF2-HMAC-SHA256) verifier guards the PIN; recovery code kept only as a PBKDF2 hash.
- Autofill: `KeyringAutofillService` collects the login fields, then opens `AutofillAuthActivity` which asks "Fill this login in <app>?" and lists matching logins before returning the dataset.
- Builds: GitHub Actions `Build APK` publishes signed APKs to release `latest`; `Gauntlet` runs emulator UI tests.
- Version 1.0 (versionCode 1).
