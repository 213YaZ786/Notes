<img src="fastlane/metadata/android/en-US/images/icon.png" width="96" alt="">

# Notes

Private notes for Android. No account, no tracking, no ads, no internet.

Formerly Amehrug: make a backup in Amehrug, restore it in Notes.

## What it does

- Notes and checklists, pinned, coloured, labelled, archived or binned.
- A long press on a note gives its actions; held and moved, it selects several.
- Select several at once and pin, colour, label, archive or bin them together.
- Checklists: Next adds a line, a handle moves one, a swipe hangs it under the
  one above. Ticked lines go last, or stay in place. Tick, untick or delete
  them all at once.
- A note made a list, or a list a note, with Undo.
- Undo and redo for the whole note, title, text, styles and list alike.
- Full text search that ignores case and accents, in the notes and the names
  of the labels, with the words found lit and shown in their place. Find does
  the same inside a note.
- Sorted by last change, creation, title or colour, pinned notes first.
- A note moved to the trash or the archive comes back with Undo for five
  seconds. The trash is emptied after 7, 30 or 90 days, or never.
- A text or pictures shared from another app become a new note. What comes in
  is checked and bounded first.
- New note and New list from a long press on the app's icon.
- A web, mail or phone address made a link opens in your own browser, mail or
  phone app.
- Pictures in a note, stored encrypted like everything else.
- A lock behind your fingerprint, face or screen lock.
- A backup sealed with a password you choose, and restore from it.
- Import from a Notally backup, Google Keep (Takeout), Quillpad, text and
  Markdown files, with labels and pictures. A note already there is not added
  again.
- A dock you can reorder by holding a button and dragging it.
- Material You colours from your wallpaper, and a layout that spreads out on
  a tablet or an unfolded screen.
- Light, dark or the system's theme, pure black by night, and a larger text
  on top of Android's font size.
- No internet. Two permissions: the system unlock prompt of the lock, and
  [Store](https://github.com/213YaZ786/Store)'s door, which tells Store when
  Notes opens and when you leave it, so an update never lands under an open
  note.
- Bold, italic, monospace and strikethrough, applied to a selection or armed
  before typing. Styles from an imported Notally note are kept.
- Export to TXT or Markdown, from an open note or from a selection on the
  wall. The file goes wherever the system picker is pointed, which needs no
  permission. Neither format carries the pictures attached to a note.

## Install

Android 12 or newer. Install and update it with
[Store](https://github.com/213YaZ786/Store), or download an APK from
[Releases](https://github.com/213YaZ786/Notes/releases). Pick `arm64-v8a`
for almost any recent phone, or `universal` if you are not sure.

## Check the file

- The file: `sha256sum Notes-<version>-<abi>.apk` must give its line in the release's `SHA256SUMS.txt`.
- The certificate: `apksigner verify --print-certs Notes-<version>-<abi>.apk` must give `4691537a9fdad164e7c35af256565821c14bb657e518344209a5ac10c8a1d49a`.

## Privacy

Your notes stay on your phone: Notes has no internet permission.

- Database: SQLCipher, key wrapped by the Android Keystore.
- Attachments: AES-256-GCM, one sealed file each, in private storage.
- Backups: AES-256-GCM, key derived from your password with Argon2id.
- Screenshots and the recents preview are blocked, cloud backup is off.

Keep a backup. A note lives in one encrypted database on one phone, and a phone
that is lost or wiped takes it with it. Settings, Backup, export, and put the
file somewhere you control.

## Thanks

GPL-3.0, see `LICENSE.md`. Notes is a fork of [Notally](https://github.com/OmGodse/Notally) by OMGodse,
released under the GNU General Public License v3.

Much of what a note does is ported from
[NotallyX](https://github.com/PhilKes/NotallyX) by Philipp Kesseler and its
authors, GNU General Public License v3.0: undo and redo, links, search, sort,
duplicate, shares, the checklist, notes made lists and back, the imports. The
search in the labels' names is from
[Quillpad](https://github.com/quillpad/quillpad), GNU General Public License
v3.0.

Under the Apache License 2.0: parts of
[AndroidX](https://github.com/androidx/androidx) (the drag of a list's lines
among them) and Android,
[Reorderable](https://github.com/Calvin-LL/Reorderable) by Calvin Liang for a
line's TalkBack actions, [OkHttp](https://github.com/square/okhttp) for the
encoding of a text file,
[Squircle CE](https://github.com/massivemadness/Squircle-CE) for the find bar,
[Apache Commons IO](https://github.com/apache/commons-io) for the bounded
reading of what is shared.

Imported notes are read with
[commonmark-java](https://github.com/commonmark/commonmark-java), BSD 2-Clause
License, and [jsoup](https://github.com/jhy/jsoup), MIT License.

Icons are Material Symbols Rounded from
[google/material-design-icons](https://github.com/google/material-design-icons),
Apache License 2.0.
