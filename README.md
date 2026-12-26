# Muse Android Control Phone

Talk to your own Muse and let it use your Android phone: read the screen, tap,
swipe, type and open apps — paired **phone-only**, with no computer, second
phone, QR code or cable.

> **Unofficial community project.** Not affiliated with, endorsed by, or
> supported by Meta. "Muse" is Meta's personal AI agent; this app is a
> third-party gadget client for your own Muse account. Use at your own risk.

## How pairing works (phone-only)

1. Install the APK from Releases.
2. Open the app and follow the setup: agree to the disclosure, turn on the
   accessibility service (on Android 13+, first allow restricted settings:
   Settings › Apps › Muse Android Control Phone › ⋮ › Allow restricted
   settings), allow microphone and notifications, set battery to Unrestricted.
3. On the pairing screen choose **Phone-only sign-in**:
   - Create an SDK token at <https://gadgets.muse.ai/settings/sdk-tokens>
     and paste it into the app.
   - Enter your Muse account email or phone number.
   - Enter the one-time code that arrives.
4. Tap **Start**. Your Muse can now operate this phone when you ask it to,
   from the floating button, the notification, or the Quick Settings tile.

The SDK token and one-time code are entered only on your phone. They are never
logged; the code and session tokens live only in memory during sign-in. Only
the minted device tokens are stored, encrypted with the Android Keystore.

Other pairing routes from upstream MuseDive (Bluetooth with a second device,
pairing file) are still present under the manual options.

## Safety

- Banking, payment, UPI and password-manager apps are **blocked by default**
  (common Indian banking/UPI apps included) and can be extended in Details.
- Password fields are never read.
- A visible notification always shows the link state with Pause/Stop/Quit.
- No shell, file, SMS, call, contacts or location commands are exposed.
- Screen content, screenshots and voice input go to your own Muse on Meta's
  servers only for the command that needs them. The latest screenshot stays in
  your Muse until replaced. Exclude sensitive apps in Details.

## Build

Requires JDK 17 and the Android SDK (platform android-36).

```sh
./gradlew :app:assembleRelease
```

The animated avatar is omitted unless NDK 27.2.12479018 is installed.

## Credits and licence

Apache License 2.0 (see [LICENSE](LICENSE) and [NOTICE](NOTICE)).

- Based on [MuseDive for Android](https://github.com/notef-neighbor/musedive-android)
  by notef (Apache-2.0): accessibility control, voice, gadget link.
- Phone-only sign-in pairing adapted from
  [android-muse-launcher](https://github.com/0xConnorRhodes/android-muse-launcher)
  by Connor Rhodes (MIT), itself adapted from hatch-login (Apache-2.0).
- Portions translated from Meta's
  [Muse Gadget SDK](https://github.com/facebookincubator/muse-gadget-sdk)
  (Apache-2.0). See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
