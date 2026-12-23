# Panasonic AC IR Remote

An unofficial Android remote for Panasonic air conditioners, for phones with an IR blaster. Tap
"30m" and the A/C switches itself off in 30 minutes, with no need to set a clock first.

<img src="docs/screenshot.png" alt="Main screen: 27°, cool mode, off in 30 minutes at 06:00" width="300">

## Why

The original remote only has a 24-hour OFF timer that depends on its own clock, and that clock
drifts. This app sends the phone's current time with every command, and turns "off in 1 hour" into
the matching OFF time in the same signal. The timer then runs in the A/C, so you can put the phone
away.

## Features

- Power, temperature (16–30 °C), mode, fan speed, swing, Powerful and Quiet
- Countdown to off: 30 min to 4 h, or a custom time up to 23 h 50 min
- Fixed 24-hour ON/OFF schedule
- nanoe-G and Auto Comfort (experimental, see below)
- Remote types DKE, JKE, NKE, CKP and RKR, with adjustable carrier frequency and pulse length
- No internet permission, no ads, no tracking

## Tested with

| Air conditioner | Original remote | Phone | Settings | Result |
| --- | --- | --- | --- | --- |
| CS-PC18QKT | PN1122 | POCO X6 Pro | DKE, 38 kHz, Longer pulses | Commands and OFF timer accepted |

Does it work with yours? Please open an issue with the same details, whether it worked or not.

## Install

There is no store release. Build it with JDK 17 or newer and the Android SDK (Platform 37):

```sh
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. Android 8.0 or newer is required.

## If the A/C does not respond

1. Point the **top edge** of the phone straight at the A/C's receiver, and move closer. Holding the
   phone lower helped in our test, even with the A/C high on the wall.
2. In Settings, try the other carrier frequencies.
3. Then try Standard pulse length, and after that the other remote types.

The **?** button in the app covers the rest.

## Good to know

- IR is one-way. The app shows what it last sent, not what the A/C is doing. If you also use the
  original remote, the app's next command overwrites those changes.
- Timers are rounded to the nearest 10 minutes, the step the original remotes use. The time shown is
  the time sent. "Exact-minute timers" in Settings turns rounding off, but your A/C may ignore it.
- CKP units treat the power signal as a toggle, so the power state shown can be wrong.

## Protocol notes

The A/C receives a 27-byte state: 8 fixed bytes, then 19 bytes with every setting and a checksum.
Where each part comes from:

| Function | Source |
| --- | --- |
| Power, temperature, modes, fan, swing, Powerful/Quiet, clock and timer fields | [IRremoteESP8266](https://github.com/crankyoldgit/IRremoteESP8266) |
| nanoe on DKE | Ion bit in IRremoteESP8266. Not confirmed for nanoe-G. |
| nanoe on other types | Captured "Patrol / e-ion" toggle, [issue 540](https://github.com/crankyoldgit/IRremoteESP8266/issues/540). Not confirmed for nanoe-G. |
| Auto Comfort | Captured on/off frames from an MKE-series remote, issue 540 |
| Mild Dry, RKR timer byte | Contributor's notes for a CS-Z9RKR, [PR 649](https://github.com/crankyoldgit/IRremoteESP8266/pull/649) |
| ECONAVI | No public code found. You can enter one read from your own remote in Settings. |

**OFF timer on DKE.** With the fields set the way IRremoteESP8266 sets them, the CS-PC18QKT did not
light its TIMER lamp. It did after two changes that copy real remote captures from
[issue 544](https://github.com/crankyoldgit/IRremoteESP8266/issues/544), made together, so it is not
known which one matters:

- bit 3 of byte 13 is set
- the time of the timer that is *not* in use is sent as `0` instead of `0x600`

**Range.** Weak pulses look shorter to an IR receiver than they are. The app can lengthen each pulse
by 50, 100 or 150 µs and shorten the gap after it to match. In an informal test, 100 µs reached
further than 0 or 50, so it is the default.

## Code

| File | Role |
| --- | --- |
| `PanasonicIrEncoder.kt` | Frames, checksum and pulse timings. Pure Kotlin. |
| `RemoteState.kt` | Current settings and the timer rules. Pure Kotlin. |
| `IrTransmitter.kt` | Wrapper around Android's `ConsumerIrManager` |
| `StateStore.kt` | Saves the settings |
| `RemoteViewModel.kt` | Turns taps into queued IR signals |
| `RemoteScreen.kt` | Jetpack Compose UI |

Run the tests, which compare frames with captures of real remotes, with `./gradlew test`.

## License

[LGPL-2.1](LICENSE). The encoder is derived from IRremoteESP8266 by David Conran and contributors.

This project is not affiliated with or endorsed by Panasonic. Panasonic, nanoe and ECONAVI are
trademarks of their owner.
