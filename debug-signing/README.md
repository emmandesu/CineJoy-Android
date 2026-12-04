# Android signing

`./gradlew assembleDebug` uses Android's standard debug key and installs as
`pk.cinejoy.hybrid.dev`. A release build keeps the existing
`pk.cinejoy.hybrid.debug` package identity. Without a signing configuration,
`./gradlew assembleRelease` produces an unsigned APK.

To sign a release, set these environment variables locally before building:

- `CINEJOY_KEYSTORE` — absolute path to a keystore outside this checkout.
- `CINEJOY_STORE_PASSWORD` — keystore password.
- `CINEJOY_KEY_ALIAS` — signing alias.
- `CINEJOY_KEY_PASSWORD` — private key password.

Android requires the existing release certificate for an in-place update.
Use the existing preview keystore only for compatibility with that build series.
Use a separate private signing key and package identity for a production app.

To package ABI-specific APKs from a signed universal release:

```sh
python3 tools/package_abi_release.py path/to/universal.apk --out-dir dist
```

The script reads the same signing environment variables. It requires Android
build tools 35.0.0 on `ANDROID_HOME` or a `--build-tools` path.
