# SPDX-License-Identifier: Apache-2.0
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
from qualify_eidolith_owner_field_apk import apk_manifest, APP, MAIN, LAUNCHER, PACKAGE


class ApkManifestTest(unittest.TestCase):
    def test_default_and_mutations(self):
        source = f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android"
            package="{PACKAGE}" android:versionName="0.2.0-eidolith-field.dev">
          <application android:name="{APP}" android:debuggable="true" android:allowBackup="false">
            <activity android:name="{LAUNCHER}" android:exported="true"><intent-filter>
              <action android:name="android.intent.action.MAIN" />
              <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter></activity>
            <activity android:name="{MAIN}" android:exported="false" />
          </application>
        </manifest>"""
        apk_manifest(source)
        for bad in (
            source.replace(PACKAGE, "com.shamelessabyss.vesperwake"),
            source.replace('allowBackup="false"', 'allowBackup="true"'),
            source.replace('</manifest>', '<uses-permission android:name="android.permission.INTERNET" /></manifest>'),
            source.replace(f'{MAIN}" android:exported="false"', f'{MAIN}" android:exported="true"'),
            source.replace(f'{MAIN}" android:exported="false"',
                           f'{MAIN}" android:exported="false" android:launchMode="singleTop"'),
            source.replace('</intent-filter>', '<data android:scheme="something" /></intent-filter>'),
            source.replace('</manifest>', '<instrumentation /></manifest>'),
        ):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                apk_manifest(bad)
