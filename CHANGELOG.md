# Changelog

All notable changes to Baandwidth Farms for Android (a virtual pet that eats the Wi-Fi,
Bluetooth and mobile phone towers it hears nearby, by LowPopLabs). The version is in `version.txt`. Each entry also
says which version of the watch project's shared pet code it was built with.

## 0.3.0 - 2026-12-04

Shared pet code: 0.4.20.

### Added
- **Mobile phone towers are food.** The pet now also eats the towers the phone hears,
  once a day each, in a food group of their own on the diet chart. There are four tower
  foods: far tower, city tower, rare tower, and the tower in use. Towers are not scanned
  for: the phone's own radio hears them anyway, and the app asks it what it hears about
  every half minute, along with Wi-Fi. A phone with no SIM still hears towers.
- **The Lookout**, a new animal, for a pet whose diet is at least 30% towers.
- **Three tower badges:** Signal bars for a first tower, Tower gourmet for tasting all
  four tower foods, and Towers, in bronze, silver and gold at 100, 1,000 and 5,000 towers
  eaten by all your pets together.
- **Towers as a favourite food**, on the pet's card.
- The food-dex and the Badges page each have a Towers section. Phone settings says when
  towers were last heard, and asks whether Location is switched on if none are.
- The meal log (Dev log) has a row for each tower eaten, with its generation, its band
  and whether it is the one in use, and counts towers in each scan row.

### Changed
- **Move or visit is reworded** so it can be followed without knowing how it works. A
  **move** sends the pet across; a **visit** shares the farm and badges, and the pet
  stays. With the watch, start on the watch, then tap "Call the other device" on the
  phone, whichever way the pet is going. The page names the watch's buttons as watch
  firmware 0.4.19 and later have them.
- **The privacy promise, in the new words.** Baandwidth Farms only listens, with one
  exception: while you have "Move or visit" open on two of your own devices, they connect
  to each other over Bluetooth to move a pet and share your farm and badges. It connects
  to nothing else, ever, and the listening itself never connects or pairs.
- **What tells one tower from another is treated as an address is:** used in memory, to
  eat each tower once a day, and never stored or logged. Only how many towers were eaten
  is kept, never which. No position is read. There is no new permission: Android answers
  with the Location permission the app already asks for Wi-Fi.
- **The save has a new format.** A pet from 0.2.0 is kept when you update, and a pet
  file written by 0.2.0 can still be received. Going back to 0.2.0 afterwards is not
  possible without starting a new egg, and 0.2.0 cannot receive a pet or a pet file from
  this version.
- A pet moves between this version and a watch on firmware 0.4.19 or later. A device on
  an older version refuses a pet from a newer one and says which to update; a visit
  still works.

### Known limits
- The worth of each tower food and the Lookout's 30% are first values and may change.
- On an open motorway the pet often does not notice it is riding: there are too few
  networks by the road for it to tell.
- A phone asleep in a pocket hears Bluetooth and towers but little Wi-Fi, because
  Android grants a sleeping phone few Wi-Fi scans.
- Towers from the second and third generation count as far towers, since Android gives
  no band for them.
- Tried on two Galaxy S22+ phones on Android 16. One of them never reported a rare
  tower, so Tower gourmet cannot be earned everywhere.

## 0.2.0 - 2026-11-27

Shared pet code: 0.4.18.

### Added
- **Pastures.** A pet lives on one device at a time and can move between your devices: a
  watch and any number of phones. The farm, the food-dex, the badges and the places are
  one collection, brought level whenever two of your devices meet. It is all under
  **Move or visit**, on the pet's card.
  - **Over Bluetooth**, to the watch or to another phone. One device waits and the other
    calls; the watch always waits, so with the watch the phone calls, also when the pet is
    coming from the watch. Each time, Android asks you to pair with a six-digit code,
    which proves both devices are in your hands, and the pairing is forgotten again when
    the exchange ends. A **visit** only brings the farms level; **sending** moves the pet.
    A pet leaves only when the other device has it safe: if the link drops, nothing is
    lost.
  - **By a file**, for when Bluetooth will not do: send the pet or the farm to a file,
    carry it across yourself, and receive it on the other device.
  - **An empty pasture.** A device whose pet has moved away says so on every tab; a
    pet can be brought to it, or a new egg started.
  - A hatched pet is never overwritten by an arriving one, the same pet cannot arrive
    twice, and test builds and released builds never trade with each other.
- **Distance badges**, on the Badges page with the watch's others. The phone does not
  measure distance yet, so here they are only ever brought over from the watch.

### Changed
- **The privacy promise has one exception, and says so.** Baandwidth Farms only listens,
  with one exception: while you have the exchange screen open on two of your own devices,
  they connect to each other over Bluetooth to move a pet and bring your farm level. It
  connects to nothing else, ever, and the listening itself never connects or pairs.
- **Two new permissions**, asked for only when you first use Move or visit over
  Bluetooth: connecting to a Bluetooth device, and being found by one. There is still no
  internet permission.
- **The save has a new format.** A pet from 0.1.0 is kept when you update. Going back to
  0.1.0 afterwards is not possible without starting a new egg.
- An exchange with the watch needs watch firmware 0.4.18 or later.

### Known limits
- Bluetooth exchanges were tried between two Galaxy S22+ phones on Android 16, and
  between one of them and the watch, with test builds. Other phones may pair differently.
- A dropped link in the middle of an exchange has not been watched on real devices, only
  in the shared code's own tests.

## 0.1.0 - 2026-11-26

Shared pet code: 0.4.15.

### Added
- **The pet on a phone.** The same pet as on the watch, built from the same code: the same
  foods, growth, forms and rules, with the same words. The pet is drawn at the phone's own
  size, and a tap pats it.
- **Screens made for a phone**: five tabs along the bottom, every word and number on them
  read from the shared code.
  - **Pet:** the pet, what it just ate, its stomach and mood, what it wants, today's
    meals, where it is and today's journal entry. Holding the pet, or tapping its name,
    opens its card, as on the watch: its name and the way to change it, its facts, and
    its favourite food.
  - **Diet:** the week's chart by food group, what has gone missing, how far the pet has
    grown, and the recent finds.
  - **Journal:** today and the week before it.
  - **Finds:** the food-dex, the badges, the places (each can be named) and the farm,
    where a pet that has lived a full life is retired and each retired pet has its
    small picture, as on the watch.
  - **More:** the pet's settings, starting over, and the way to the phone's settings.
- **Listening in the background** for Bluetooth and Wi-Fi, with the screen off and while the
  phone sleeps. It only listens: it never connects to, pairs with or answers anything.
- **Starts again by itself** after the phone restarts, the app is updated, or Android
  closes it. Hearing Wi-Fi then needs Location set to "Allow all the time", which the app
  offers and does not require; without it the pet hears Bluetooth alone until the app is
  opened.
- **Privacy as on the watch.** Only the kind of food, badges and scrambled habitat prints
  are kept. No names, no addresses, no position. The app has no internet permission and is
  left out of Android's backups.
- **Sound** follows the phone: none while it is on silent or vibrate.
- **The phone keeps its own screen.** The pet's picture never dims or goes dark by itself.
- **Carried or still**, from the phone's significant-motion sensor, so the pet can tell a
  ride and "Off the grid" asks that it was carried, as on the watch. The sensor missed a
  whole drive made with the phone in a pocket, so the phone also counts as carried while
  the fixed networks around it keep changing from one scan to the next.
- **Dev log**, one of the pet's settings and off unless turned on: a meal log in the watch's
  format (time, kind of food, value, signal strength; no names, no addresses), which can be
  saved to Downloads or deleted from the Phone settings page. While it is on, More also
  offers a preview of every stage and form, as the watch does.
- **Phone settings**, a page of the phone's own: the listen switch, Wi-Fi after a restart,
  the meal log, and what the app keeps.

### Known limits
- Tried on one phone, a Galaxy S22+ with Android 16. A whole night asleep off its charger
  has not been watched yet. Telling a drive by the changing networks was worked out from
  one day's log of two drives and has not yet been watched on a drive itself.
- Networks on 5 and 6 GHz are eaten as well as 2.4 GHz, which the watch cannot hear, so a
  phone pet's diet may lean further toward Wi-Fi than a watch pet's.
