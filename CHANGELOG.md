# Changelog

All notable changes to Baandwidth Farms for Android (a virtual pet that eats the Wi-Fi and
Bluetooth it hears nearby, by LowPopLabs). The version is in `version.txt`. Each entry also
says which version of the watch project's shared pet code it was built with.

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
