# DroidDeck Gyro

Unofficial builds of [DroidDeck](https://github.com/Droid-Deck/DroidDeck) with one addition: the pad's motion can come
from a connected controller's gyro instead of the handheld's. Steam sees it as the gyro of DroidDeck's Steam Deck,
DualShock 4 or DualSense pad, so Steam Input's gyro settings (gyro as mouse and the rest) apply to it, including over
Steam Remote Play.

## Settings

Controller > Device settings:

- **Gyro source**: Auto (player 1's controller when Android exposes its gyro, otherwise the handheld), Controller or
  Handheld.
- **Controller gyro axes**: Auto, PlayStation or Nintendo. Auto uses Nintendo axes for controllers with Nintendo's
  vendor ID (Switch Pro and controllers in Switch mode) and PlayStation axes for everything else.

The row under Gyro source lists the connected controllers whose gyro Android exposes. Android 12 or newer is needed.
Whether a controller's gyro is exposed depends on the phone's kernel driver for it: DualSense and DualShock 4 normally
are; Switch Pro controllers are when the kernel has the hid-nintendo driver.

The built-in controller mode must be Steam Deck, Steam Controller, DualShock 4 or DualSense. Xbox 360 has no gyro.

## Installing

Download the APK from [Releases](../../releases). It installs as its own app, **DroidDeck Gyro**
(`com.droiddeck.launcher.gyro`), next to official DroidDeck, with its own runtime, Steam sign-in and games. Each new
build updates it in place.

To build with DroidDeck's own app ID instead, set the repository variable `GYRO_APP_ID_SUFFIX` to `none`. Such builds
are signed with DroidDeck's public test key, so they replace another test-key install (SDL3DroidDeck, for example) with
data kept, but Android refuses them over an official DroidDeck.

## How the builds are made

`gyro-tools` (the default branch) holds only this README, `gyro/gyro.patch` and the workflows. `main` is an untouched copy of DroidDeck from when the fork was made.

- **Sync DroidDeck + gyro patch** (daily, or by hand with any DroidDeck tag or branch): applies the patch to the newest
  DroidDeck release, commits the result to the `gyro` branch and starts DroidDeck's own Build APK there. If the patch no
  longer applies, it opens an issue.
- **Publish release**: turns each successful build into a release with the APK.

The sync needs a repository secret named `SYNC_PAT`: a fine-grained personal access token for this repository only,
with **Contents**, **Workflows** and **Actions** set to read and write.

The approach follows [SDLApiDroidDeck](https://github.com/pablo89898991/SDLApiDroidDeck). DroidDeck is GPL-3.0, and so
are these builds.
