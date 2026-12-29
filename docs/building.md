# Building, signing and unlocking

[← Back to the overview](../README.md)

## Building

You need JDK 17 or later and the Android SDK with `platforms;android-36.1` and `ndk;28.2.13676358`. Gradle fetches what is
missing once you have accepted the licences.

```sh
./gradlew assembleFullRelease       # app/build/outputs/apk/full/release/
./gradlew assemblePlayRelease       # app/build/outputs/apk/play/release/
./gradlew testFullDebugUnitTest     # add NETWORK_TOOLS_LIVE=1 to include the tests that use the internet
```

Written in Kotlin with Jetpack Compose. Protocols and scanning are in `core`, without Android code, so they run in plain
unit tests. `platform` holds what needs Android, `ui` the screens, and `cpp` the few lines of C that open a
terminal on the phone. `tools/build_oui.py` refreshes the list of MAC
address makers from the IEEE, `tools/build_models.py` the list of model names from Google Play, and `tools/build_remotes.py`
the infrared remotes.

A pushed tag also publishes the APK as a GitHub release. So does a commit on `master` whose message ends with a line such as
`Release-Tag: one-tap-scenes`, once the build and all unit tests have passed. The first line of the message becomes the title, and the
rest the description.

## The two builds

Every push builds two APKs. Open the run under **Actions** and download one from *Artifacts*.

| | NetworkTools | NetworkTools-play |
|---|---|---|
| For | Installing yourself | Publishing in a store |
| Target | Android 12 (API 31) | Android 16 (API 36) |
| MAC addresses of other devices | Yes | Only from devices that announce their own |
| Apps known by name | All | Those with an icon |
| Paid features | With a token | Not yet |

Android hides MAC addresses from apps that target newer versions, and Google Play accepts only apps that do. That is
the main reason for two builds. Play Protect may warn that the first one was made for an older version of Android.

Both are signed with the key in this repository, which is public, so anyone can sign with it. Before you publish the
app, sign it with a key of your own: set `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` when building.

## Unlocking

Firewall, malware detection and PCAPNG files are paid features. Outside Google Play, a token unlocks them. It is made for one
phone and checked without a server:

1. The user opens **Unlock** and sends you the installation code shown there.
2. You make the token: `java tools/UnlockToken.java issue ABCD-EFGH-JKLM-NPQR`
3. The user enters the token.

The token `BYPASS` unlocks everything on any phone. Anyone who reads this page can use it, so take it out of `Unlock.kt`
before you sell anything.

Only the holder of the private key can make tokens. If you publish your own version of the app, make a key pair of your own
once with `java tools/UnlockToken.java new-key`. The private key is stored in `.network-tools` in your home folder. Never
commit it, and keep a copy: with a new key, all earlier tokens stop working.

An installation code survives a reinstallation, but not a factory reset or a different signing key. Purchases through
Google Play are not set up yet, so these features stay locked in the store build.
