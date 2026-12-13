# Candy Focus permanent signing

Generate a private Android release keystore on a trusted computer and keep a separate encrypted backup. Never commit it to GitHub.

Set these repository Actions secrets under Settings > Secrets and variables > Actions:

- FOCUS_KEYSTORE_BASE64: base64 of your private JKS file
- FOCUS_STORE_PASSWORD
- FOCUS_KEY_PASSWORD
- FOCUS_KEY_ALIAS

Only builds with all four values enable the fork updater. Manually dispatch Candy Focus Android APK with publish enabled to create a stable GitHub Release. Temporary keys remain for test APKs only; Android cannot update an existing package signed by another key. Back up existing favorites before a one-time migration. Future releases must increment version name and code and keep the same key. The updater requires a GitHub SHA-256 asset digest, exact package ID, greater version code and matching signer before invoking Android's installer.
