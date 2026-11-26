# Baandwidth Farms for Android

*A virtual pet that eats the Wi-Fi and Bluetooth it hears nearby.*

The phone version of [Baandwidth Farms](https://github.com/lowpoplabs/VirtualPet)
(two a's: it is a pun on "baa"). The watch version lives in the VirtualPet
repository. This project runs the same pet on an Android phone by building the
watch's shared C code, not by rewriting it. It only listens: it never connects
to, pairs with or probes anything it hears. By **LowPopLabs**.

**Status:** early. The whole pet runs on the phone: the watch's own screens,
drawn by the shared code with LVGL, in a picture the size of the watch's
screen enlarged to the width of the phone. Tap, hold and swipe work as on the
watch, and the pet is saved between runs. It does not listen yet: it is fed
made-up food, and the app asks for no permissions.

## Layout

| Folder | What it is |
| --- | --- |
| `VirtualPet/` | The watch project, as a git submodule pinned to one commit. Only `VirtualPet/app/` is used here: the shared pet code (`app/src`, `app/include`). |
| `pet/` | The pet, for Android: the shared code and LVGL built with the NDK, the host that stands in for the watch (`pet/src/main/cpp/pet_host.c`: screen, touch, time, battery, saving, sound), and the Kotlin that runs it. Apart from the app so that a watch app can use it later. |
| `phone/` | The phone app. |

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

The first build also downloads LVGL, at the version the watch project's
simulator names (`VirtualPet/sim/CMakeLists.txt`), so the two cannot drift
apart: moving the submodule's pin moves LVGL with it.

## Tests

The watch project's seven test programs (`VirtualPet/sim/*_test.c`) are
built for Android too and run on a phone or emulator, to show the shared
code behaves there as it does on the watch. Build first, then:

```powershell
.\test.ps1
```

It works with the phone locked. With more than one device attached, name
one: `.\test.ps1 -Device emulator-5554`.

## How it fits together

- The shared app is laid out for the watch's 410x502 screen, so that is the
  size it is drawn at here. The phone enlarges the picture, which makes
  small text a little soft.
- The pet has one thread of its own (`Pet.kt`). Everything that calls the
  shared code runs there, because LVGL must not be called from two threads.
- The app being out of sight is the watch's dark screen: nothing is drawn,
  meals are counted up, and "N eaten while away" greets you on return.
- The pet's save and the settings are two small files in the app's private
  folder. Android's backup is switched off for the app.
- Sounds are not played while the phone is on silent or vibrate.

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
