# Baandwidth Farms for Android

*A virtual pet that eats the Wi-Fi and Bluetooth it hears nearby.*

The phone version of [Baandwidth Farms](https://github.com/lowpoplabs/VirtualPet)
(two a's: it is a pun on "baa"). The watch version lives in the VirtualPet
repository. This project runs the same pet on an Android phone by building the
watch's shared C code, not by rewriting it. It only listens to what is
around it; the one thing it ever connects to is another of your own devices,
to move a pet (see Privacy). By **LowPopLabs**.

<!-- lpl:links -->
**[Download v0.2.0](https://github.com/lowpoplabs/VirtualPet-Android/releases/latest)** · **[Install](https://lowpoplabs.github.io/VirtualPet/#install-android)** · **[Changelog](CHANGELOG.md)** · **[Ko-fi](https://ko-fi.com/lowpoplabs)**
<!-- /lpl:links -->

**Status:** early. It has been tried on one phone. To install it, download
the `.apk` file from the
[newest release](https://github.com/lowpoplabs/VirtualPet-Android/releases/latest)
on the phone and open it; the
[install page](https://lowpoplabs.github.io/VirtualPet/#install-android) has
the steps. It is not in the Play Store. Installing a newer release over an
older one keeps the pet.

The pet itself is drawn by the shared code with LVGL, at the phone's
own size. The screens around it are the phone's own, five tabs along the
bottom, with every word and number read from the shared code:

- **Pet:** the pet, what it just ate, its stomach and mood. Holding the pet
  opens its card.
- **Diet:** the week's chart, growth, and recent finds.
- **Journal:** today and the week before it.
- **Finds:** the food-dex, badges, places and the farm.
- **More:** the pet's settings and the phone's.

The pet is saved between runs. Once allowed, it listens for Bluetooth,
Wi-Fi and mobile phone towers in the background and eats what it hears, and
starts listening again by itself after the phone restarts or the app is
updated.

Not yet watched: a whole night with the phone asleep, and the pet telling
that it is being carried or driven about. See also "Known limits" in the
[changelog](CHANGELOG.md).

Known limit: when the listener starts with no screen open (after a restart,
an update, or Android closing the app), Android refuses it Wi-Fi, because
that needs the Location permission "while using the app". It then listens
for Bluetooth alone, and its notification says so. Opening the app puts
Wi-Fi back. The app offers a way round this, "Keep hearing Wi-Fi after a
restart", which asks for Location "Allow all the time". It is optional, and
no position is read either way.

## Privacy

- Baandwidth Farms only listens, with one exception: while you have the
  exchange screen open on two of your own devices, they connect to each
  other over Bluetooth to move a pet and bring your farm level. It connects
  to nothing else, ever, and the listening itself never connects or pairs.
- While a phone waits for that call it announces only that it is waiting,
  with no name, and each exchange is paired afresh with a six-digit code.
  The app asks Android to forget the pairing when the exchange ends.
- Scans are the phone's ordinary ones: unlike the watch's Wi-Fi scan, which
  is silent, Android's sends the same probe it sends whenever the phone
  itself looks for networks.
- It keeps what kind of food each thing was, badges, and scrambled 16-bit
  prints of the fixed networks that mark a habitat. No addresses and no
  network or device names are stored or logged. A name is shown while it is
  eaten and then wiped.
- Addresses are used in memory only: for a salted hash, so nothing is eaten
  twice in a day, and to make the prints.
- Towers are not scanned for: the phone's own radio hears them anyway, and
  the app asks it what it hears. What tells one tower from another is
  treated as an address is: used in memory for the same salted hash, and
  never stored or logged. Only how many towers were eaten is kept, never
  which.
- The app has no internet permission, so it cannot send anything anywhere,
  and Android's backup is switched off for it.
- Android will not let any app hear Wi-Fi or towers without the Location
  permission. No position is read. Bluetooth is declared as never used for location.

## Layout

| Folder | What it is |
| --- | --- |
| `VirtualPet/` | The watch project, as a git submodule pinned to one commit. Only `VirtualPet/app/` is used here: the shared pet code (`app/src`, `app/include`). |
| `pet/` | The pet, for Android: the shared code and LVGL built with the NDK, the host that stands in for the watch (`pet/src/main/cpp/pet_host.c`: screen, touch, time, battery, saving, sound), and the Kotlin that runs it. Apart from the apps so that both use the same one. |
| `phone/` | The phone app. |
| `wear/` | The Wear OS watch app, just begun: it is to show the phone's pet on the watch's face, and does not listen. It asks the phone over Android's own link between a watch and its phone, which uses Google's `play-services-wearable` library. Not yet tried on a watch, and not in any release. |

## Build

Needs Android Studio, for its Java and the Android SDK its setup wizard
downloads. Gradle fetches itself, and the first build fetches the NDK
(28.2.13676358) and CMake (3.22.1) into the SDK.

```powershell
.\build.ps1
```

```powershell
.\build.ps1 -Install
```

The second also installs the app on a phone plugged in with USB debugging
switched on. The app's version is in `version.txt`.

What these build is the test build. It is an app of its own, "Baandwidth
Farms test" (`com.lowpoplabs.baandwidthfarms.test`), with its own pet, and
sits beside a release on the same phone without touching it: Android will
not put a build signed with one key over a build signed with another. Once
allowed to listen it runs its own listener, so remove it when done if the
release is listening too.

The test build also carries the tower test, a second icon named "Tower
test" (`phone/src/debug`; none of it is in a release). Every half minute it
notes what kinds of mobile phone towers the phone hears, into
`towerlog.csv`: the kind, band, channel and strength of each, which fields
the phone filled in, and how many were also in the scan before. Tower food
is to be designed from that. It listens only. A tower's identifiers are
held in memory while the test runs, to tell one from another, and are never
written; a tower in the log is "number 7 of this run", and the operator is
"operator 2". No position is read. It keeps the processor awake while it
runs, so it costs more battery than the pet does.

The first build also downloads LVGL, at the version the watch project's
simulator names (`VirtualPet/sim/CMakeLists.txt`), so the two cannot drift
apart: moving the submodule's pin moves LVGL with it.

## Tests

The watch project's eleven test programs (`VirtualPet/sim/*_test.c`) are
built for Android too and run on a phone or emulator, to show the shared
code behaves there as it does on the watch. Build first, then:

```powershell
.\test.ps1
```

It works with the phone locked. With more than one device attached, name
one: `.\test.ps1 -Device emulator-5554`.

## Packaging a release

The version is `version.txt`; the app and the release file both read it.
Add a CHANGELOG entry headed `## <version> - <date>`, commit, then:

```powershell
.\package.ps1
```

It writes `releases\BaandwidthFarms-Android-<version>.apk` and prints its
SHA-256. It refuses to run without a changelog entry for the version, with
uncommitted changes, or without a key to sign with.

A release is signed with a key that is never kept in the project. The
build is told where the key file is, and its password, through two
environment variables, `BF_KEYSTORE` and `BF_KEYSTORE_PASSWORD`, so that
the password need never be written to a file. With a password manager
that can run a command with secrets filled in, such as 1Password's `op`,
the password goes straight from the vault to the build. Give the variable
a reference to the vault's entry in place of the password:

```powershell
$env:BF_KEYSTORE = "C:\somewhere\outside\the\project\baandwidthfarms.jks"
```

```powershell
$env:BF_KEYSTORE_PASSWORD = "op://<vault>/<item>/password"
```

```powershell
op run -- powershell -File .\package.ps1
```

`op run` swaps the reference for the password, for that one command only.
`package.ps1` stops if it is handed a reference that was not swapped.

The older way still works: a `keystore.properties` file (not tracked)
holding the path and the password in plain text, described at the top of
`phone/build.gradle.kts`. It is not read when the two variables are set.

Android only accepts an
update signed with the same key as the app it replaces, so the key must be
kept safe for as long as the app lives: lose it, and nobody can update
without uninstalling, which loses their pet.

## Moving a pet, and one farm

A pet lives on one device at a time. The pet's card (hold the pet, or tap
its name) has "Move or visit", with two ways for two devices to meet.

**Over Bluetooth** (`PetExchange.kt`). One device waits and the other calls.
The watch always waits; a phone can call a watch or a waiting phone, or wait
for a phone. Each side chooses whether it only visits, which brings the two
farms level, or sends its pet. Before a byte of the exchange passes, the link
is paired with a six-digit code: the watch shows it and Android asks for it
on the phone; between two phones Android shows the same number on both. A
pet leaves only when the other device has said it holds it, saved, and a
dropped link loses nothing. The bytes and the rules are the shared code's
(`pet_link.h`); the phone only carries them.

**By a file**, between two phones:

- **Send the pet to a file.** It leaves once the file is written, closed
  and read back whole, and this phone's pasture is then empty: a fence with
  its gate open. Until another device has received it, the file is the pet.
- **Receive from a file.** The pet in it moves in, if the pasture is empty
  or holds an unhatched egg; a hatched pet refuses the arrival.
- **Visit.** The farm and badges alone go to a file; receiving it on
  another device joins them into that device's.

An empty pasture eats nothing, still learns places and earns place badges,
and can be given a new egg. The farm, the badges and the place badges are
joined whenever a file passes, so they come out the same on every device.
Habitats stay on the device that learned them, and are never in a file.

The file is a parcel made by the shared code, the same one the watch and
the simulator use, so a pet can be passed to the watch project's simulator
and back (`virtualpet_sim --receive`, `--send`). A test build's parcels are
marked, and a test build and a release never trade, by file or over
Bluetooth. The watch cannot take a file.

## Dev log (the meal log)

The pet's settings, on the More tab, have a "Dev log" row, as on the watch.
It is off unless you turn it on, and while it is off nothing is logged at
all. Turned on, the phone writes `foodlog.csv` in the app's private folder:
one row a meal, with the time, the kind of food, its value and the signal
strength, a battery row every ten minutes, and after each Wi-Fi scan a
`scan` row counting the networks heard and eaten on each band and the towers
since the scan before. A tower's row gives its generation, its band and
whether it is the one in use, and nothing that says which tower. **Unlike the watch's, it never holds names, and
never any addresses.**

The file has the watch's columns, so the watch project's tools read it:

```powershell
..\VirtualPet\sim\build\pet_replay.exe foodlog-phone-20261202-0900.csv --as-logged
```

Two buttons appear on the "Phone settings" page while there is a log: one
copies it to the phone's Downloads folder, the other deletes it. While Dev
log is on, the More tab also has "Preview every form", which shows each stage
and form in the pet's square, a tap moving on, as holding the "Settings"
title does on the watch.

## How it fits together

- The shared app is asked for the pet alone (`pet_only` in `pet_host.c`):
  it draws the pet's square and none of the watch's pages. The square's
  size is chosen once at start-up, as wide as the screen but no more than
  two fifths of its height, and the shared code draws the pet at exactly
  that many pixels, so nothing is stretched.
- Everything around the pet is the phone's own (`MainActivity.kt`, five
  tabs; `PetTab.kt`, `PetCard.kt`, `DietTab.kt`, `JournalTab.kt`,
  `FindsTab.kt`, `MoreTab.kt`). It works nothing out for itself: names, moods,
  journal entries and counts are read from the shared code through
  `pet_ui.h`, the same functions the watch's pages use, so the two cannot
  come to say different things. The shared code says when to read again,
  and hands over the line about what was just eaten (`notice`).
- That line may hold a name. It is shown for its few seconds and wiped,
  and is not held at all while the app is out of sight.
- What the owner does (a setting, a name, a favourite food, retiring,
  starting over) is handed to the shared code, which applies it, saves and
  makes its sound, exactly as the watch's own buttons do. A setting is
  stepped back or on, as on the watch. Retiring and starting over ask
  first, with a button that must be held until it fills.
- All the setting up (the listen switch, Wi-Fi after a restart, the meal
  log, about and privacy) is on a "Phone settings" page,
  `SettingsActivity.kt`, reached from the More tab.
- The pet has one thread of its own (`Pet.kt`). Everything that calls the
  shared code runs there, because LVGL must not be called from two threads.
- The app being out of sight is the watch's dark screen: nothing is drawn,
  meals are counted up, and "N eaten while away" greets you on return.
- The pet's save, the settings and the number that scrambles the habitat
  prints are three small files in the app's private folder. Android's backup is switched off for the app.
- Sounds are not played while the phone is on silent or vibrate.
- Listening is a foreground service (`ListenService.kt`), set up as Pet
  Listener's tests found works with the screen off: a filtered Bluetooth
  scan, and a Wi-Fi scan asked for every 31 seconds. The maker and service
  numbers in its filters were checked against the Bluetooth SIG's published
  lists.
- What is heard goes through the shared `pet_hearing` (the same file the
  watch uses), which decides what food each thing is, keeps it from being
  eaten twice in a day, and makes the prints and place names for habitats.
  `pet_sense.c` here only passes things over and writes the meal log.
- The phone lights and darkens its own screen (`screen_managed` in
  `pet_host.c`), so the pet's picture never goes dark by itself.
- Each Wi-Fi scan is one "scan" to the pet's places. Networks on 5 and
  6 GHz are eaten too, which the watch cannot hear.
- Carried or still comes from the phone's "significant motion" sensor,
  which fires once when the phone starts being walked or driven about and
  costs almost nothing while it waits. The pet is "carried" for a scan if it
  fired since the scan before. From there the shared code tells a ride as
  on the watch, by the networks going by, and "Off the grid" asks that the
  phone was carried. The sensor needs no permission and says nothing of
  where the phone is. A phone without one makes no guess.
- The sensor misses some journeys: in a pocket on a drive it fired once
  and not again. So the networks are asked as well. Lying still, a phone
  hears about nine in ten of its fixed networks again from one scan to the
  next; driven, almost none. When fewer than half of four or more are heard
  again, the phone counts as carried from the next scan until a scan is
  mostly among the networks of a moment ago. It uses only the counts the
  ride rule already makes from scrambled prints held in memory.

## Working with the submodule

A submodule is one git repository sitting inside another as a guest. The
`VirtualPet` folder is a complete copy of the watch repository with its own
history. This repository does not store those files. It stores two things:

- `.gitmodules`, a small text file giving the folder and the address it
  comes from.
- The **pin**: the one commit of the watch repository that the folder must
  be at.

The pin never moves by itself. When the watch project releases a new version,
this project stays on the old one until someone moves the pin and commits
that. So the phone pet is always built against a known version of the shared
code.

### Cloning

A plain clone leaves `VirtualPet` empty. Ask for the submodule too:

```powershell
git clone --recurse-submodules <address of this repository>
```

If it was cloned without, fill the folder in afterwards:

```powershell
git submodule update --init
```

### After pulling

`git pull` brings a new pin but does not move the folder to it. Do that with:

```powershell
git submodule update
```

### Which version is pinned

```powershell
git submodule status
```

This prints the pinned commit and the nearest release, for example
`b8b89e8... VirtualPet (v0.4.8)`. A `+` in front means the folder is at a
different commit from the pin (`git submodule update` puts it back). A `-`
means the folder has not been filled in yet.

The watch project's own version file says the same thing:

```powershell
Get-Content VirtualPet\firmware\version.txt
```

### Moving to a newer watch version

Two steps: move the folder to the new release, then commit the new pin here.
`git -C VirtualPet` means "run this git command inside the VirtualPet folder".

```powershell
git -C VirtualPet fetch --tags
```

```powershell
git -C VirtualPet checkout v0.4.9
```

```powershell
git add VirtualPet
```

```powershell
git commit -m "Shared code: VirtualPet 0.4.9"
```

Use the tag of the release wanted in place of `v0.4.9`. To take whatever is
newest on the watch project's `main` instead of a named release, replace the
first two commands with `git submodule update --remote VirtualPet`.

Rebuild and run the tests after the checkout and before the `git add`. If
the new version does not work here, `git submodule update` at that point
puts the folder back to the old pin and nothing is lost.

### Things to know

- Do not edit files inside `VirtualPet`. Changes to the shared code are made
  in the watch repository; this project then moves its pin.
- Inside `VirtualPet`, git says "HEAD detached". That is normal: the folder
  sits at one exact commit, not on a branch.
- `git status` here showing `modified: VirtualPet (new commits)` means the
  folder is at a different commit from the pin. Either commit it (to move
  the pin) or run `git submodule update` (to go back).

## Compatibility

- **Phones:** Android 12 or later. Built for and tested on a Galaxy S22+ with
  Android 16. Other makers' phones may be stricter about what runs in the
  background; none have been tried.
- **To build:** Android Studio on Windows (the scripts are PowerShell).

## Credits

[LVGL](https://lvgl.io) (MIT) draws the pet. The pet itself is the
[VirtualPet](https://github.com/lowpoplabs/VirtualPet) project's shared code.

## Support

Provided as-is. Bug reports welcome via GitHub Issues. No Discord, no custom
work, no promises on turnaround.

## License

[MIT](LICENSE).
