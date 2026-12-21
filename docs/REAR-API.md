# Making an APK rear-ready

The baseline for patching an existing APK (or writing your own) so it uses the whole rear screen: its
background runs behind the cameras, and its buttons and text stay where you can see and touch them.

Nothing here needs root. Points marked *HyperOS* were read from HyperOS 4.0.8 (Android 17) on a Xiaomi
17 Pro Max. The rest comes from Rear Deck and its rear kit.

## What an app gets, patched or not

| | Unpatched | Rear-ready |
|---|---|---|
| Where it runs | A 680×596 window beside the cameras | The real rear display, 976×596 |
| Behind the cameras | A soft glow in the app's colour | The app's own background |
| Gestures | Same | Same (back from the right edge, home from the bottom) |
| `FLAG_SECURE` screens and DRM video | Black | HyperOS shows them normally |
| While the phone is locked | Closed off until you unlock | HyperOS decides, from a fixed list that patching cannot join |

## The quick way: three manifest entries and one file

Inside `<application>` in `AndroidManifest.xml`:

```xml
<!-- HyperOS: allow this app on the rear display. -->
<meta-data android:name="miui.rear.policy" android:value="1" />

<!-- Rear kit: background behind the cameras, content clear of them. -->
<provider
    android:name="app.reardeck.kit.RearFitProvider"
    android:authorities="YOUR.PACKAGE.NAME.rearfit"
    android:exported="false" />
```

And next to `<application>`, directly inside `<manifest>`:

```xml
<!-- Lets the kit reach Rear Deck, to stop double taps turning the rear screen off. -->
<queries><provider android:authorities="app.reardeck.contract" /></queries>
```

Then add `rear-kit/dist/rearfit.dex` to the APK as its next `classesN.dex` (step 3 below). No smali
edits are needed. The kit follows every activity by itself, only acts on the rear display, and leaves
the app unchanged on the front.

`rear-kit/sample` is a complete example: an ordinary screen with nothing rear-specific in its code.

### How the fit works

The kit lets the window reach the edges of the panel, then adds padding to the app's root view for the
camera side. Android draws a view's background underneath its padding, so the root's colour, gradient
or image carries on behind the cameras while everything inside moves clear.

### Double taps

HyperOS turns the rear screen off on a double tap, and it counts two quick presses of the same button.
The kit opts every activity out of that, whatever its `reardeck.fit` value. The setting is out of reach
of ordinary apps, so Rear Deck applies it on the app's behalf; that is what the `<queries>` entry is for.
Without Rear Deck running, everything else still works and double taps turn the screen off as usual.

### Choosing the fit

`reardeck.fit` can go on the application or on a single activity. The activity's value wins.

```xml
<meta-data android:name="reardeck.fit" android:value="fill" />
```

| Value | Effect |
|---|---|
| `extend` | The default: background everywhere, content in the usable area |
| `fill` | The window fills the panel and nothing is padded. For video, games and apps you lay out yourself |
| `none` | The layout is left alone |

With `fill`, protect just the views that matter. In smali, with the view in `v0`:

```smali
invoke-static {v0}, Lapp/reardeck/kit/RearFit;->keepClear(Landroid/view/View;)V
```

### When the background does not carry on

Apps that paint their whole interface themselves (Jetpack Compose, Flutter, Unity) also paint their own
background, inside the padding. Their window background is what shows behind the cameras, so set it to
match in the activity's theme:

```xml
<item name="android:windowBackground">@color/your_app_background</item>
```

If an app fights the kit, add `reardeck.window` with the value `safe` to the application. Rear Deck will
then keep it in the window beside the cameras, exactly like an unpatched app.

## The panel

976×596 px, landscape, with 101 px rounded corners. The left 296 px are the camera side, reported by
HyperOS as a display cutout. The lenses are circles of radius 140.5 px centred on (148, 149) and
(148, 447), so there is visible screen around and between them, which is why extending the background is
worth it. The usable area is x 296–976. Keep buttons about 40 px in from the right-hand corners.

## Patch, sign, install

You need apktool and the Android build tools. Try it on an app you can easily reinstall first.

1. Unpack the APK, then edit `app-src/AndroidManifest.xml` as above:

   ```powershell
   apktool d app.apk -o app-src
   ```

2. Rebuild it:

   ```powershell
   apktool b app-src -o app-rear.apk
   ```

3. Add the kit. If the APK already has `classes.dex` and `classes2.dex`, rename a copy of `rearfit.dex`
   to `classes3.dex`. The numbers must not skip.

   ```powershell
   jar uf app-rear.apk classes3.dex
   ```

4. Align it:

   ```powershell
   zipalign -p 4 app-rear.apk app-rear-aligned.apk
   ```

5. Sign it with your own key:

   ```powershell
   apksigner sign --ks my.keystore app-rear-aligned.apk
   ```

A re-signed APK has a new signature, which has consequences:

- It cannot update the original. Uninstall that first, which deletes its data, or change the package name.
- Google sign-in, push messages and integrity checks (banking apps especially) often stop working.
- Split APKs must all be signed with the same key and installed together with `adb install-multiple`.

Check that HyperOS accepts it:

```powershell
adb shell am start --display 1 -n your.package/.YourActivity
```

`Activity not started, unknown error code 102` means it did not see `miui.rear.policy`. In Rear Deck, a
rear-ready app has a blue dot on its icon.

## Optional: talking to Rear Deck

Authority `app.reardeck.contract`, with the same `<queries>` entry as above.

**Facts about the screen**, open to any app:

```kotlin
val info = contentResolver.call(Uri.parse("content://app.reardeck.contract"), "display", null, null)
```

| Key | Type | Meaning |
|---|---|---|
| `api` | int | Contract version, currently 1 |
| `width`, `height` | int | Rear panel in pixels |
| `safe_left`, `safe_top`, `safe_right`, `safe_bottom` | int | Space to keep clear on the full panel |
| `corner_radius` | int | Panel corner radius |
| `lens_x`, `lens_top_y`, `lens_bottom_y`, `lens_radius` | float | Lens positions, for effects around the cameras |
| `covered` | boolean | The rear is face down or in a pocket |
| `on_rear` | boolean | The calling app is what the rear is showing |
| `on_stage` | boolean | It is in the window beside the cameras, so ignore the `safe_*` values |

The same values come back as one row from `query("content://app.reardeck.contract/display")`, with
booleans as 0 or 1.

**Actions**, through the same `call`: `toFront`, `close`, `openApps`, `openAlerts`. They only work for
the app the rear is showing at that moment, and Android vouches for the caller, so one app cannot move
or close another. Each returns `ok`, plus `error` when it is false. If Rear Deck is not installed, `call`
throws `IllegalArgumentException`.
