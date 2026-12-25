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
| Off-server backups | The database is dumped only at each deploy, onto the same disk: one broken disk loses everything | **needs a decision**: where to, and root on the server |
| Download page says what the app does today | It asked for a server address and an account made by an administrator | **done** |
| Password reset with a recovery code | A forgotten password locked a person out; there is no mail server, so a code is shown once at sign-up | **done** |
| Export everything | Leaving must be as easy as joining: one ZIP with all PDFs | planned |
| Delete my account | From the app and the web, without asking an administrator | planned |
| Sign-up on the web | So that an account does not need the phone first | planned |

## 2. A calmer look

| Item | Status |
|---|---|
| Home around documents: four quick actions, favourites, folders, recent | **done** |
| Tools in three clear groups | **done** |
| Viewer with pinch zoom and full screen | **done** |
| Camera controls with labels | **done** |
| Calmer page editor: fewer controls at once | planned |
| Tablet and landscape layout: list and document side by side | planned |
| Accessibility pass with a screen reader and the largest text size | planned |

## 3. Keeping order

| Item | Status |
|---|---|
| Folders, favourites, trash with restore, on phone and web | **done** |
| Find words inside an open document, on phone and web | **done** |
| Filter by type and date | **next** |
| Move, tag and rename several documents at once | **next** |
| Notes on a document | **next** |
| Find duplicates | planned |

## 4. PDF tools

| Item | Status |
|---|---|
| Sign, add text, black out | **done** |
| Password, watermark, page numbers, smaller file, selectable text | **done** |
| Print | **done** |
| Merge, split, reorder | **done** |
| Fill in forms (tap a field, type) | planned |
| Open PDFs that are locked with a password | planned |

## 5. Capturing

| Item | Status |
|---|---|
| Share pictures and PDFs from any app into Scanova | **done** |
| Shortcuts on the app icon, quick-settings tile | **done** |
| QR code and barcode reader | **done** |
| Book mode: two pages in one photo | planned |
| Whiteboard mode | planned |
| Business card to contact | planned |
| Home-screen widget | planned |

## 6. Everyday help

| Item | Status |
|---|---|
| Read aloud, without the internet | **done** |
| Read aloud with the screen off | planned |
| Reminders: when a bill is due, when an ID card or passport expires | **next** |
| Receipts to a spreadsheet (date, shop, total) | planned |
| Private folder behind the fingerprint | planned |

## 7. On the web

| Item | Status |
|---|---|
| Folders, favourites and trash | **done** |
| Upload by button or by dropping files, PDFs and pictures | **done** |
| Previews in the list (a small picture made by the server) | **done** |
| Edit pages: turn, reorder, delete | planned |
| Install as an app | planned |
| Two-step sign-in for administrators | planned |

## 8. Sharing with others

| Item | Status |
|---|---|
| Links with an end date and a password | planned: needs a design for access without an account (stopping guesses, ending a link early) |
| Shared folders between members | planned, after links |

## Order of the next rounds

Finished last: **Safe and findable** (recovery code, find inside a document, previews on the
web, camera labels, download page).

1. **Everyday help (next):** reminders, filters, several documents at once, notes.
2. **Yours to take along:** export everything, delete my account, sign-up on the web.
3. **Bigger screens and capture:** tablet layout, book mode, whiteboard, widget.
4. **Together:** links, then shared folders.
