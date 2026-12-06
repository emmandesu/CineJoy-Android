# Android signing

`./gradlew assembleDebug` uses Android's standard debug key and installs as
`pk.cinejoy.emflo.dev`. Release builds use `pk.cinejoy.emflo`.
Without a signing configuration, `./gradlew assembleRelease` produces an unsigned APK.

To sign a release, set these environment variables locally before building:

- `CINEJOY_KEYSTORE` — absolute path to a keystore outside this checkout.
- `CINEJOY_STORE_PASSWORD` — keystore password.
- `CINEJOY_KEY_ALIAS` — signing alias.
- `CINEJOY_KEY_PASSWORD` — private key password.

The 1.0.0 release uses a dedicated production key. Sign future release builds
with that key so Android can install them as updates. Keep an offline backup of
the private keystore and its password.

To package ABI-specific APKs from a signed universal release:

```sh
python3 tools/package_abi_release.py path/to/universal.apk --out-dir dist
```

The script reads the same signing environment variables. It requires Android
build tools 35.0.0 on `ANDROID_HOME` or a `--build-tools` path.
