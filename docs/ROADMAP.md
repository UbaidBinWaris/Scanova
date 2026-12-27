# Scanova — Roadmap

What Scanova can do, what comes next, and why. The contract for how things work is
[ARCHITECTURE.md](ARCHITECTURE.md); this file only says *what* and *in which order*.
Update the status here in the same change that finishes an item.

**The aim:** one app that anyone can use for their papers, from a student photographing
notes to a family keeping its contracts. It works on the phone without an account and
without the internet. Backup is optional, encrypted, and on a server its owner controls.

Fixed decisions the plan respects: no text AI and no chat (only specialised image models);
documents are English; admin work happens on the web, never in the app.

Status: **done** · **next** (the coming round) · planned · needs a decision

## 1. A safe base

| Item | Why it matters | Status |
|---|---|---|
| Known-vulnerable packages replaced, weekly security check green again | The check has failed since late November and hid new findings | **done** |
| Backup of both databases and the keys, every night | The databases were dumped only at each deploy. The keys were in no backup, and without them the stored files cannot be read | **done**; the server's owner switches it on once with `backup-setup.sh` |
| A copy of the backups and the stored files in another place | The nightly backup lies on the server's own disk and holds no PDFs or photos: it helps after a mistake or a damaged database, not when the disk breaks | **done**; the server's owner chooses the place (a USB disk or online storage) and switches it on once |
| Backups encrypted by themselves | The set with the keys is protected only by the server's disk encryption. It must be encrypted before a copy goes anywhere else | **done**: the second copy is, contents and names |
| Old versions of the vault's keys removed | A deleted document could in theory be read again from an old copy of the key database | **done** |
| Old entries of the activity log cleared after a set time | The log grew without end | **done**: after a year |
| Slow database queries recorded, without their contents | A slow one would go unnoticed | **done** |
| Download page says what the app does today | It asked for a server address and an account made by an administrator | **done** |
| Password reset with a recovery code | A forgotten password locked a person out; there is no mail server, so a code is shown once at sign-up | **done** |
| Export everything | Leaving must be as easy as joining: one ZIP with all PDFs, from the app and the web | **done** |
| Delete my account | From the app and the web, without asking an administrator. The phone can keep the documents | **done** |
| Sign-up on the web | So that an account does not need the phone first | **done** |

## 2. A calmer look

| Item | Status |
|---|---|
| Home around documents: four quick actions, favourites, folders, recent | **done** |
| Tools in three clear groups | **done** |
| Viewer with pinch zoom and full screen | **done** |
| Camera controls with labels | **done** |
| Calmer page editor: fewer controls at once | **done** |
| Tablet and landscape layout: list and document side by side | **done** |
| Accessibility pass with a screen reader and the largest text size | **done** for the app; the website is still to come |

## 3. Keeping order

| Item | Status |
|---|---|
| Folders, favourites, trash with restore, on phone and web | **done** |
| Find words inside an open document, on phone and web | **done** |
| Filter by type and date, on phone and web | **done** |
| Move, tag and rename several documents at once, on phone and web | **done** |
| Notes on a document, found by the search | **done** |
| Find duplicates | **done** |
| Text of receipts in the right order: today the phone sometimes reads "Sugar 2 kg" before the shop's name, so a suggested title or reading aloud can start in the wrong place | planned |

## 4. PDF tools

| Item | Status |
|---|---|
| Sign, add text, black out | **done** |
| Password, watermark, page numbers, smaller file, selectable text | **done** |
| Print | **done** |
| Merge, split, reorder | **done** |
| Fill in forms (tap a field, type), on the phone | **done** |
| Open PDFs that are locked with a password, on phone and web | **done** |

## 5. Capturing

| Item | Status |
|---|---|
| Share pictures and PDFs from any app into Scanova | **done** |
| Shortcuts on the app icon, quick-settings tile, home-screen widget | **done** |
| QR code and barcode reader | **done** |
| Book mode: two pages in one photo | **done** |
| Whiteboard mode | **done** |
| Business card to contact | **done** |

## 6. Everyday help

| Item | Status |
|---|---|
| Read aloud, without the internet | **done** |
| Read aloud with the screen off | **done** |
| Reminders: when a bill is due, when an ID card or passport expires. The phone suggests the date it read | **done** |
| Receipts to a spreadsheet (date, shop, total) | **done** |
| What was spent, by month and shop, worked out on the phone from the receipts | planned |
| Private folder behind the fingerprint | **done** |

## 7. On the web

| Item | Status |
|---|---|
| Folders, favourites and trash | **done** |
| Upload by button or by dropping files, PDFs and pictures | **done** |
| Previews in the list (a small picture made by the server) | **done** |
| Edit pages: turn, reorder, delete | planned |
| Fill in forms in the browser | planned |
| Install as an app | planned |
| Two-step sign-in for administrators | planned |
| When the last backup ran, in the admin console | planned |

## 8. Sharing with others

| Item | Status |
|---|---|
| Links with an end date and a password, for people without an account; on phone and web ([design](sharing-design.md)) | **done** |
| Shared folders between members, with invitations; on phone and web | **done** |
| Tell people when something new is in a shared folder | planned |

## Order of the next rounds

Finished last: **Finishing touches** (calmer page editor, accessibility pass, private folder, find duplicates,
read aloud with the screen off).

1. **The web, complete (next):** edit pages, fill in forms, install as an app, two-step sign-in for administrators,
   when the last backup and the last second copy ran, and the accessibility pass there.
2. **What was spent:** text of receipts in the right order first, then the overview by month and shop.

No data warehouse: it would need a readable copy of everybody's papers in one place, which the encryption
exists to prevent. Overviews are worked out on the phone, from what its owner can read anyway.
