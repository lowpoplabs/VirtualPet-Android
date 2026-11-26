# Baandwidth Farms for Android

*A virtual pet that eats the Wi-Fi and Bluetooth it hears nearby.*

The phone version of [Baandwidth Farms](https://github.com/lowpoplabs/VirtualPet)
(two a's: it is a pun on "baa"). The watch version lives in the VirtualPet
repository. This project runs the same pet on an Android phone by building the
watch's shared C code, not by rewriting it. It only listens: it never connects
to, pairs with or probes anything it hears. By **LowPopLabs**.

**Status:** just started. There is no app to build yet.

## Layout

| Folder | What it is |
| --- | --- |
| `VirtualPet/` | The watch project, as a git submodule pinned to one commit. Only `VirtualPet/app/` is used here: the shared pet code (`app/src`, `app/include`). |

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
