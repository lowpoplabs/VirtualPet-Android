# Changelog

All notable changes to Baandwidth Farms for Android (a virtual pet that eats the Wi-Fi and
Bluetooth it hears nearby, by LowPopLabs). The version is in `version.txt`. Each entry also
says which version of the watch project's shared pet code it was built with.

## 0.1.0 - 2026-11-25

Shared pet code: 0.4.8.

### Added
- **The pet on a phone.** The same pet as on the watch, built from the same code: the same
  foods, growth, forms, screens and rules. Its picture is the watch's screen, enlarged to
  the width of the phone; tap, hold and swipe work as on the watch, and the phone's back
  gesture closes an open page.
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
- **Desk mode.** Plugged in, with "Screen" set to "stays on", the phone's screen stays lit
  while the pet is showing.
- **Dev log**, in the pet's Settings and off unless turned on: a meal log in the watch's
  format (time, kind of food, value, signal strength; no names, no addresses), which can be
  saved to Downloads or deleted from under the pet.

### Known limits
- The Dev log row reads "names" when on, the watch's wording. The phone writes no names.
- The picture is drawn at the watch's size and enlarged, so small text is a little soft.
- On battery the picture goes dark after 15 seconds without a touch, as the watch does.
- Settings shows three rows that do nothing on a phone: Brightness, Wrist raise and Touch.
- The phone does not tell carried from still, so the pet cannot tell a ride, and "Off the
  grid" does not ask that it was carried.
- Networks on 5 and 6 GHz are eaten as well as 2.4 GHz, which the watch cannot hear, so a
  phone pet's diet may lean further toward Wi-Fi than a watch pet's.
