# Qualification of standard Android packages

CI uses Android build-tools 35.0.0 to inspect the actual manifest and verify APK signing. It records size, package, version, signing identity and APK SHA-256. The offline app requests no Android runtime or network permissions, but declares one app-local signature-protected receiver permission from AndroidX. Experimental native or instrumentation packages never pass the standard gate.

An owner-signed production candidate needs an explicit, independently verified certificate fingerprint:
```sh
python3 tools/verify_apk.py app-release.apk --build-tools "$ANDROID_HOME/build-tools/35.0.0" \
  --kind release --owner-cert "$OWNER_APK_CERT_SHA256" --result release-package.json
```

This does not sign or publish and never needs a private key or password. Debuggable packages, debug signers, development version strings, and mismatched certificates fail closed. Installation, same-signer upgrade, retained progress, actual screenshots and verified public download SHA-256 are separate gates. Different debug signers cannot upgrade each other. Never suggest uninstalling an existing preview without establishing a progress backup. See the [official apksigner documentation](https://developer.android.com/tools/apksigner).
