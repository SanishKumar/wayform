# Android application

The Android app provides a searchable offline catalog of four synthetic VoiceGIS venues, floor maps, native route previews and manual step-by-step guidance. Starting guidance requires an explicitly confirmed starting place and current operating conditions. The selected venue and authored stairs-exclusion option survive process restarts; active journeys and location confirmations do not. No network permission is requested.

The opening screen places search and venue controls over the venue map. At Meridian Park Medical Campus, the overview shows roofed buildings, grounds and outdoor features. Building footprints, storey counts, paths and feature positions come from the sample venue package. Roof finishes, windows, foliage detail and shadows are illustrations.

The route view frames the selected path and keeps the floor picker, route information and actions in a dock. The **3D** cutaway uses floor finishes, shaded walls and thresholds to make rooms and corridors easier to distinguish. **2D** shows a simpler floor plan. Both views use the same room polygons, doorway openings, floor changes and route coordinates. During guidance, the highlighted point belongs to the current instruction. Advancing the instruction can change the displayed floor. Pinch to zoom, drag while zoomed, or use the map's screen reader zoom actions.

**Start** opens a confirmation with the chosen starting place and conditions. With no existing conditions file, the confirmation offers simulated open paths for ten minutes. The visitor can change the origin, scan a sign or choose different conditions before starting. Route options also exposes the conditions panel, which simulates open paths, closed lifts or a 30-second expiry in the bundled fictional venues. These simulations are not operator reports. Each active journey owns a native policy lease. The host checks wall and monotonic clocks before displaying the initial result, advancing a step and at the lease's timer deadline. Expiry, clock failure, changed conditions, recovery and suspension remove the route. Backgrounding requires a new location confirmation. Movement and arrival are confirmed manually; there is no continuous positioning.

**I'm not here** pauses the trip, clears the previous origin and opens **Where are you now?** Search for a visible room or floor, scan a venue sign or enter its code. Closing the picker leaves **Choose current location** available. A recognized sign or selected room produces a fresh preview to the same destination. Confirm the new starting place to resume under the selected conditions. Expired conditions still block guidance.

For a physical phone check, open the [fictional Asterion sign](images/asterion-east-sign.png) on a second screen. During an Asterion sample journey, tap **I'm not here → Scan QR sign**. Expect **Central Concourse · Ground · anchor-g-east** in the preview. Confirm only for the simulated journey. The typed-code fallback accepts `voicegis://asterion/g/east`.

QR scanning uses the optional camera permission only when the scanner is opened. A typed-code fallback uses the same native resolver. Recognition proposes a start; the user must confirm being beside the named sign. Unknown or foreign codes cannot confirm a position. Speech selects an installed English voice that does not require a network connection. Every read-aloud action checks the native lease, and changing steps, expiry, recovery and suspension stop speech. Written directions remain available if no offline voice is installed.

Minimum clear width, maximum slope and surveyed zero-step requirements are saved on the device. In the four bundled legacy venues, enabling any of these requirements withholds route previews and guidance because the packages lack physical measurements.

**Survey routes** opens a separate offline planning screen. Android's document picker accepts a draft mobility bundle up to 1 MiB. The native loader validates the original bytes, including duplicate property names, before the app offers endpoints. Choose two endpoints, set at least one mobility requirement and select **Check route**. The result names the selected segments, total distance, evidence records and evaluation time, or explains why a path could not be selected. Changing endpoints or requirements clears the result. Importing a replacement clears the previous file even when the new one fails. Leaving this screen releases the imported data.

Imported files use the device UTC clock at the moment of assessment. The built-in fictional clinic opens at a 90 cm width and replays a fixed instant. Its width chips recalculate immediately and its example profile stays separate from saved visitor requirements. Private imports always use the current time, even if their ID matches the example. The review profile accepts reviewed field-survey records up to 30 days old, honors earlier expiry and allows entrance-transform uncertainty up to 0.25 m. These are prototype settings for file review. The app supplies no trusted policy issuers in this mode. An edge that requires an operational policy cannot qualify without it. The assessment is a dated planning result, separate from live sample-venue guidance.

The conditions panel also accepts a legacy overlay JSON file through Android's document picker. Reads are limited to 64 KiB. Original bytes reach the native parser, which checks duplicates, venue/package binding, closure references and validity before use. Importing or replacing conditions withdraws the current trip first; failed imports cannot restore it. Conditions remain in memory and must be loaded again after process death. The import does not authenticate the operator or establish that the reported conditions match the physical venue.

The app targets Android 8.0 (API 26) and later on arm64 or x86_64. Build requirements are JDK 17, the pinned Rust toolchain, Android platform 36 and NDK 28.2.13676358. The Gradle wrapper pins Gradle 8.13 and its distribution checksum.

From the repository root on Linux or macOS:

```sh
bash scripts/build-android-core.sh
cd apps/android
./gradlew :app:assembleDebug :app:lintDebug
```

On Windows, generate the native outputs on a compatible build host or download the matching `android-native-core` artifact from a successful workflow run, verify its source commit and unpack it into `target/android-mobile`. Then run `gradlew.bat` from `apps/android`. `-PwayformNativeDir=/absolute/path` selects another native output directory. Generated Kotlin and `.so` files must come from the same build; UniFFI checks their interface checksums at runtime.

The APK is written to `apps/android/app/build/outputs/apk/debug/app-debug.apk`. This is a development build, not a signed store release. Android CI compiles both device test and app APKs and runs lint; a successful build alone does not establish device behavior.

For the public demo, run `./gradlew :app:assemblePreview` from `apps/android`. The preview uses a release-derived, non-debuggable build with its own application ID, `app.wayform.preview`, and the build host's development signing key. Its APK is `app/build/outputs/apk/preview/app-preview.apk`. The GitHub prerelease provides the distributed APK and its SHA-256 digest. Independently rebuilt APKs can have different signing certificates.

With an arm64 or x86_64 emulator/device connected:

```sh
cd apps/android
./gradlew :app:connectedDebugAndroidTest
```

Device tests exercise the actual native library, verified catalog and route preview, rejection of corrupt packages, SQLite reopen and failed-write preservation. Sample assets are copied from the pinned compatibility source at build time; their original README and source lock are included in the APK. They are not surveyed real venues. Hash verification detects changed bytes, not publisher authenticity or physical accessibility.

The app was checked on an Android 15 / API 35 x86_64 emulator: all eighteen device tests and two JVM unit tests passed. They cover native package loading, persistence, search, previews, recognized/foreign check-in payloads, lease expiry and clock rollback, closed lifts, location recovery, backgrounding, venue switching, hard requirements and rejected condition imports. Survey tests check direct and alternate paths, missing and expired evidence, strict imports, profile changes and failed replacements. Lint reported no errors. Physical camera recognition and voice audibility still require phone checks. The app limits stored venue packages to 1 MiB to keep database rows within older Android cursor windows.

Map coordinates use the venue's plan axes. Pinch and pan change the view; the reset control restores it. Route strokes never exceed the core's checked physical drawing width, and are withheld if its graphic assessment has issues. Endpoint markers are screen-space annotations. Floor changes do not imply a detected user position. The preview has no current operational lease and must not be presented as live guidance.
