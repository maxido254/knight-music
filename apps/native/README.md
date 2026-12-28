# K-night Admin (native app for Windows and Android)
One Kotlin / Compose codebase, no web view. Build: Actions, **Build native admin app**.

## One-time: a fixed Android signing key
Without it every build is signed differently, so a new APK will not install over the old one and cannot read the saved sign-in.

    keytool -genkeypair -keystore knight.jks -alias knight -keyalg RSA -keysize 2048 -validity 20000

Add two repository secrets (Settings, Secrets and variables, Actions): `KNIGHT_KEYSTORE_B64` (the file as base64) and `KNIGHT_KEYSTORE_PASSWORD`.
Keep `knight.jks` safe and never commit it.
