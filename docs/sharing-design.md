# Sharing — the design

Decided on 2026-12-27, before the code. The contract that came out of it is in
[ARCHITECTURE.md](ARCHITECTURE.md) §5.6 and §7; this file keeps the reasons, and what was
decided against.

## What it is for

1. **Links.** "Here is the contract you asked for." A person sends documents to someone who has
   no account: a landlord, an office, a friend. It ends by itself, and can be ended early.
2. **Shared folders.** "Our papers." Members of the same server put documents where the others
   can see them: a family, flatmates, a small association.

Not meant: editing the same document together, comments, public pages, sharing between servers.

## What must hold

- Nobody can guess their way in, however many tries they have.
- Ending access takes effect at once, for people who have the page open as well.
- A link shows the pages and the title. Never the note, tags, reminder, folder, recognised text
  as such, or the untouched original photo: those can say more than the person meant to send
  (a crop or a blackout is only in the finished page).
- Sharing never moves a document: it stays its owner's, under the owner's key and quota. Whatever
  happens to a link, a folder or another person, nobody loses their own papers.
- The database alone still opens nothing.

## Links

**The address** is `https://<site>/s/<link id>#<secret>`: the secret is 128 random bits and stands
after the `#`, the part of an address browsers never send. So it is in no server log, and the
preview robots of chat apps, which fetch every address they see, get an empty page and do not
count as an opening. The page's script hands the secret over in a `POST`.

**Opening** exchanges the secret (and the password, when there is one) for a *visit*: a random
token in an `HttpOnly` cookie that is only sent for this one link's path. The server keeps its hash. A visit
lasts 12 hours at most and never longer than the link. Every single request, for each file too,
looks at the link again: ended, over, its owner's account disabled or its document in the trash
means "not found" from that moment.

**An end date is not optional**: 1, 7, 30 or 90 days in the apps, a year at most in the API.
Forgotten links are the usual way documents leak years later.

**The password** is for links that go through a channel others can read. It is hashed with Argon2id
like an account's. Because people choose short ones for this, the number of tries is limited for
the whole life of the link: after 20 wrong ones it stops for good. A try is counted *before* it is checked, so
many at the same time do not get more. Without the secret nobody even gets to try, so a stranger
cannot use this to stop a link.

**One answer for every refusal.** Unknown, wrong secret, ended, over, owner gone: all the same `NOT_FOUND`.

**Only the web server can open links** (`/internal/web/v1/links`, never proxied by the edge). The
public API gains nothing that answers without an account.

**The owner sees** their links with the documents, the end date, how often it was opened and when last, can
copy the address again and end it. For copying it again the secret is also kept encrypted under the owner's
profile key. When an administrator resets a password, which is what happens when an account may be in the wrong
hands, that person's links and open invitations end.

### Decided against

| Idea | Why not |
|---|---|
| Secret in the path | Ends up in logs, browser sync and chat previews |
| Encrypting the file again with a key from the link (as some services do) | The server holds the keys anyway (§5.2), so it would protect from nobody, cost a second copy, and show old pages after an edit |
| A signed token instead of a row per visit | Could not be ended before it runs out |
| Pausing after wrong passwords instead of stopping | A patient guesser gets through a short password in the end |
| "View only, no download" | Cannot be kept: whoever can see a page can save it. It would only pretend |

## Shared folders

**A shared folder is a list of documents, not a place they move to.** Everybody's documents stay in their own
library and storage. Someone who leaves, or is removed, takes theirs along: they are out of the folder, and
still in their library. Deleting the folder deletes no document.

| | Owner | Can add | Can look |
|---|---|---|---|
| See and download all documents, save a copy to the own library | ✓ | ✓ | ✓ |
| Add own documents, take them out again | ✓ | ✓ | |
| Take out anybody's document; rename; invite; remove people; delete the folder | ✓ | | |

Nobody changes a document of someone else. That keeps the rule simple, and spares everyone the question of
whose version counts when two phones edit the same page without the internet.

**Invitations are links too, for one person and seven days.** Scanova sends no e-mail and never
checked whose an address is: anyone can sign up as `sara@example.com`. Inviting by address could
therefore hand the folder to a stranger. Instead the owner sends an invitation through a messenger where they
already know who is at the other end. It works once. If the wrong person used it, the right one
cannot, so it is noticed; and the owner sees who joined, with name and address, and can remove them.

**No copies on the phone.** The phone's library is encrypted, synced and works offline because every document in it
belongs to its person. Documents of others are fetched when they are opened and are kept in memory only, so that
"removed from the folder" is true for the phone as well. The price: shared folders need the internet.
Whoever wants to keep one saves a copy.

### Decided against

| Idea | Why not |
|---|---|
| Inviting by e-mail address | Addresses are not verified (above) |
| Members editing each other's documents | Conflicts between offline phones; and a mistake would cost someone else's paper |
| Wrapping each document key again for each member | The API checks every request and holds the keys, so it would add rows and rotation work, not protection |
| Syncing shared folders to every phone | Copies that outlive the access |

## Limits

100 links per person, 50 documents in a link; 50 shared folders per owner, 50 people and 500 documents in a folder,
20 open invitations per folder. Generous for people, and enough to keep a script from filling the database.
