# Android release APK

The `Build and Publish Signed Android APK` workflow builds and verifies the signed
release APK when run manually or when a `v*` tag is pushed. A tag also publishes
the APK as a GitHub release. Debug APK builds remain available from the
`Build Android Debug APK` workflow.

## One-time signing setup

Create and securely back up a persistent upload keystore. Do not commit the
keystore or its passwords:

```sh
keytool -genkeypair -v -keystore my-upload-key.jks -alias upload \
  -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 my-upload-key.jks | gh secret set ANDROID_RELEASE_KEYSTORE_BASE64
```

Set `ANDROID_RELEASE_STORE_PASSWORD` and `ANDROID_RELEASE_KEY_PASSWORD` as
repository Actions secrets with the passwords chosen above. Keep the keystore
and passwords backed up; losing the key prevents updates signed with it.

The release signing certificate must also be registered with the Android OAuth
client in Firebase/Google Cloud for Google Sign-In to work in installed release
builds. Register the upload certificate SHA-1, and the Play App Signing
certificate SHA-1 as well if distributing through Google Play.
