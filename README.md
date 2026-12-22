# Rear Deck

**Your apps, your notifications and a ChatGPT made for the rear screen of the Xiaomi 17 Pro Max.**
It runs on top of Xiaomi's own rear software instead of replacing it. Uses Shizuku. No root.

<p>
  <img src="docs/images/chatgpt-home.png" width="32%" alt="ChatGPT on the rear, ready to listen">
  <img src="docs/images/chatgpt-listening.png" width="32%" alt="Dictating, with rings around both lenses">
  <img src="docs/images/chatgpt-pictures.png" width="32%" alt="A reply with pictures">
</p>

The empty left side is where the cameras sit. An app's background colour carries on behind them.

## Install

You need a Xiaomi 17 Pro Max with USB debugging on, [Shizuku](https://shizuku.rikka.app/) and a Windows
computer with `adb`. Built and tested on HyperOS 4.0.8 (Android 17, China ROM).

```powershell
.\install.ps1
```

It installs [the APK in `dist/`](dist), then checks for Shizuku and the official ChatGPT app and opens the
page for whichever is missing. `.\install.ps1 -Check` only looks. Then follow the steps in the app.

If PowerShell blocks the script, use `powershell -ExecutionPolicy Bypass -File install.ps1`.

## Gestures

| On the rear home | Opens |
|---|---|
| Swipe up from the bottom | Your apps |
| Swipe left from the right edge | Notifications |
| Swipe right | Xiaomi's rear camera (unchanged) |
| Swipe down | Xiaomi's Assistant and pinned cards (unchanged) |

| With an app open | Does |
|---|---|
| Swipe down from the top | Front screen, app shape, Alerts, Close |
| Swipe left from the right edge | Back |
| Swipe up from the bottom | Home; the app waits in the drawer |
| Cover the rear for a moment | Sends the app to the front (can be changed) |

Press and hold an app in the drawer to open it on the front, pin it, silence its pop-ups or hide it.

## ChatGPT

Opening ChatGPT from the rear drawer gives it big controls: a microphone, a tick when you have finished
talking, the model name at all times, and a model and thinking picker. Your own ChatGPT app does the work
on a hidden display. It is not modified, and it is the normal app when you open it on the front.

- The conversation is ChatGPT's own drawing of it, so pictures, tables and code look right and scroll.
- The corner button shows the whole app, for typing, attachments or old chats.
- If you are signed out, it offers to open ChatGPT on the front to log in.
- Made for ChatGPT 1.2026.349. Details are in [apps/chatgpt](apps/chatgpt/README.md).
- An update to ChatGPT may rename its buttons. The affected control stops working until Rear Deck is
  updated; the whole app still works. "Big ChatGPT controls" in settings turns all of this off.

## After restarting the phone

Shizuku has to be started again, because it runs without root. Rear Deck then reconnects by itself.
Until then the rear screen is simply Xiaomi's.

## Good to know

- **Auto-off.** An app left untouched for 4 minutes lets the rear screen sleep; waking it brings the app back.
  Choose 2, 4 or 10 minutes, or never, in settings. Talking to ChatGPT or waiting for its answer doesn't
  count as untouched. It has no effect while Android's "stay awake while plugged in" is keeping screens on.
- **Battery saver.** Rear Deck has to be set to "No restrictions" (App info, Power). HyperOS freezes
  it in the background otherwise, and the swipes stop working. The app tells you if this is off.
- **Locked phone.** Nothing new can be opened from the rear while the phone is locked, apart from Xiaomi's
  camera, and Alerts shows only as much as your lock screen is set to. An app you already had open stays
  usable; "Keep the open app usable" turns that off.
- **Rear PIN (optional).** Pick a four-digit code and the apps it may open, and you can use those on the
  rear without unlocking the phone. While a Rear PIN is set, every app needs it on a locked phone, even
  one that was already open. It is asked for again when the rear sleeps, is covered, or is left alone.
  Five wrong tries start a delay and ten block it until the phone is unlocked. It protects the rear only,
  and is only as private as the people who know it: leave banking and password apps off the list.
- **Two shapes.** Apps open phone-shaped, except landscape-only ones, which open wide. Change it for one
  app from its panel, or for all of them in settings.
- **Black screens.** Banking apps and protected video show black beside the cameras. A rear-ready APK
  avoids that; see [docs/REAR-API.md](docs/REAR-API.md).
- **HyperOS updates** can change what this relies on. If gestures stop, check for a newer build.

## How it works

HyperOS refuses to show most apps on the rear display and refuses overlay windows from other apps, so:

- `server/` runs as the shell user through Shizuku. It watches the rear touch panel for edge swipes,
  owns a private virtual display (the "stage") that ordinary apps run on, and moves apps between screens.
  ChatGPT gets a second one at the front screen's density, because it draws the replies in all of its
  windows at one size and would otherwise shrink the text on the front.
- `ui/RearActivity` is a see-through window above Xiaomi's rear home. It draws the drawer, the pop-ups
  and the stage's pixels, and passes touches to the app on the stage.
- `core/RearController` holds all of the behaviour. `core/NotificationHub` mirrors the notification shade
  in memory; nothing is stored or sent anywhere.
- `server/ChatBridge` reads ChatGPT's screen and presses its buttons; `ui/ChatScreen` is the big rear UI.
- `rear-kit/` is the drop-in kit for patching APKs so they use the full rear screen.

## Building

Open the folder in Android Studio, or:

```powershell
.\gradlew.bat :app:assembleRelease
```

Release builds are signed with the debug key of the computer that made them. The phone will want the APK
from `dist/` uninstalled before it accepts one you built yourself.

## Credits

[MiRearScreenSwitcher](https://github.com/AntiOblivionis/MiRearScreenSwitcher) showed that
`miui.rear.policy`, the rear proximity sensor and per-display wake locks work without root. The lens
positions are measurements published by the HyperRear project. No code was taken from either.
