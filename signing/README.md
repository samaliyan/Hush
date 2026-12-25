# APK signing key

Every published APK must be signed with the same key, otherwise Android refuses to install it as an update.
The release workflow checks the signature of the built APK against `cert-sha256.txt`. **Never lose the key**:
installed copies of the app could no longer be updated.

The workflow takes the key from two repository secrets:

* `SIGNING_PASSWORD`: the password of the key.
* `SIGNING_KEY_B64`: the key file itself (`base64 -w0 hush.p12`). While this secret is missing, `hush.p12` from this
  folder is used.

## To do: take the key out of the public repository

`hush.p12` is encrypted (PKCS#12), but anybody can download it and try passwords for as long as they like.

1. Keep a copy of `hush.p12` and its password in a safe place outside GitHub.
2. Add the secret `SIGNING_KEY_B64` (Settings → Secrets and variables → Actions).
3. Run the release workflow once; then delete `hush.p12` from this folder.

The file stays in the git history, so its safety still depends on the password. A long random password (20 or more
characters) is safe; with a short one, treat the key as known to others and move to a new key.

Local builds without the password are signed with the Android debug key (fine for testing only).
