# Haolei Android — open-source developer edition

Haolei is an offline-first English–Mara dictionary app maintained by Laitei for Mara language preservation. Credit belongs to the entire Mara language community. This independent code-only edition is released under Apache License 2.0 for original software source code. It is separate from the production app and private repository.

- [Official Android app](https://play.google.com/store/apps/details?id=org.marareih.haolei)
- [Haolei website](https://dic.marareih.org/)
- [Open-source web/API software](https://github.com/laiteichozah/HaoleiDictionary)

## Developer setup

Use JDK 21, Android SDK 36, Python 3 and the Gradle wrapper. Generate the synthetic development asset before building:

```sh
python3 tools/prepare_oss_fixtures.py
./gradlew testDebugUnitTest assembleDebug
```

The example build uses the distinct application ID `org.marareih.haolei.oss`, a separate `haolei-oss://` scheme, neutral artwork, and an inert `https://example.invalid/` API base URL to avoid hitting the live service. The generated seed consists entirely of fictional test entries, not valid Mara vocabulary. The database is excluded from Git. Tests use synthetic fixtures, including the old-WAL recovery fixture (no actual dictionary or personal user data). Official app links and Play signing are not registered in this edition. For backend experimentation use your own authorized service and local data, not the production endpoints.

## License and data

The Apache-2.0 license applies only to original source code for which the copyright holders have granted rights. Dictionary entries, production datasets, translations, editorial records, user data and signing keys are private and intentionally excluded. Fonts retain the SIL OFL licenses in `docs/licenses/`; Gradle wrapper and dependencies retain their upstream licenses. Store screenshots and production branding PNG/WebP files are excluded. Do not infer permission to redistribute linguistic resources from the software license.

This source edition is a development starting point, not a signed or published Play Store build. The official application and production repository remain untouched.

Full Android build verification is performed by CI; this edition uses a separate application identity and is not an official signed release. The optional API integration test is restricted to an explicitly configured, independent test backend.
