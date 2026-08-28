# Firestore data model

Firestore has no tables and no DDL. A collection exists only while it holds a document, so this
file plus `data/remote/model/*.kt` and `FirestoreSchema.kt` are the schema.

Seven top-level collections, flat rather than nested. Subcollections were considered and rejected:
the family-lookup screen queries children across all families, which is awkward under
`parents/{id}/children` and needs collection-group indexes for no benefit at this scale.

```
staff/{uid}                     who may use the app
classrooms/{name}               the rooms; doc id IS the room name
parents/{parentId}              guardians
children/{childId}              ── parentId ──▶ parents
tags/{tagId}                    church hardware; doc id IS the NFC id
tagAssignments/{assignmentId}   ── tagId ──▶ tags, parentId ──▶ parents, childId? ──▶ children
attendance/{attendanceId}       ── childId ──▶ children, parentId ──▶ parents
```

## Relationships

| From | Field | To | Notes |
|---|---|---|---|
| `children` | `parentId` | `parents` | many children to one parent |
| `children` | `activeWristbandId` | `tags` | nullable mirror of the current loan |
| `tags` | `heldByParentId` | `parents` | null means available |
| `tags` | `heldByChildId` | `children` | null on a fob (loaned to the family) |
| `tagAssignments` | `tagId`, `parentId`, `childId?` | `tags`, `parents`, `children` | audit history |
| `attendance` | `childId`, `parentId` | `children`, `parents` | `wristbandId`/`fobId` are snapshots, not links |
| `children` | `childClass` | `classrooms` | matched by name — the room's name is its document id |
| `attendance` | `className` | `classrooms` | snapshot of the room that session, not a link |

There are no foreign-key constraints — Firestore has none. Referential integrity is the
repository's job, which is why every multi-document change goes through a batch.

## Decisions worth remembering

**The current holder lives on the tag document.** Claiming a tag is then a single-document
write, which cannot half-apply. Deriving "is this tag out?" from `tagAssignments` instead would
need a query plus a write, with a race in between — and "a tag is out with exactly one family"
is the invariant this app exists to protect.

**Parent name and phone are denormalised onto each child.** Firestore cannot join. Family
lookup shows child name, parent name and phone together, so copying them makes that screen one
query instead of one read per row. Renaming a parent must fan out to their children; the
repository does this in a batch. Lookup happens constantly, renames almost never.

**`sessionDate` is a `yyyy-MM-dd` string.** "Today's attendance" becomes an equality match
rather than a timestamp range: cheaper, and no composite index.

**Times are epoch millis from the device, not `serverTimestamp()`.** Server timestamps resolve
only once they reach the backend, so an offline check-in would show a blank time to the person
who just performed it. The trade-off is real: with one phone per classroom, clock skew between
devices can reorder events by however far apart their clocks are. Worth revisiting if ordering
across devices ever matters more than immediate display.

**Writes are not awaited.** `TagRepository.commitLocally` fires `commit()` and returns on the
local write. Firestore applies a batch to its on-disk cache synchronously and owns replay from
there, but the `Task` that `commit()` returns resolves only on *server* acknowledgement — so
awaiting it means a room with no signal waits forever for a check-in that already succeeded.
The desk sees the queue rather than a spinner: `syncStatus()` counts documents whose snapshot
metadata still reports `hasPendingWrites`, which stays accurate across process death because
Firestore replays the queue on relaunch. Only genuine rejections — rules, malformed documents —
reach the failure listener; losing the network is not one. Tests call `awaitPendingWrites()`
when they need server truth.

**The cache is explicitly persistent and uncapped.** `FirebaseModule` pins
`PersistentCacheSettings` at `CACHE_SIZE_UNLIMITED`. Persistence is already the Android default,
but the default is a 100MB LRU that may evict, and the whole offline story depends on the roster
still being there. A few hundred children is nothing worth evicting.

**A tag loan is a merge, never a `set`.** `TagRepository.claim` writes with
`SetOptions.merge()` and stamps `firstSeen` only when the pool has never seen that tag before.
A plain `set` replaces the whole document, which silently wiped `NfcTag.label` and re-dated
`firstSeen` on every check-in — a fob owned for a year looked like it joined the pool that
morning. The loan changes some fields; it does not re-create the tag.

**Models carry `@IgnoreExtraProperties`.** Every `children` document holds a stray `stability`
boolean that nothing in this codebase wrote, and Firestore warns once per document per read for
any undeclared field — a hundred-odd log lines per snapshot. The annotation also makes a rolling
upgrade safe: an older handset must be able to read a document a newer one wrote without
tripping over a field it has never heard of.

**A room's name is its document id.** `Child.childClass` and `Attendance.className` have
always held the room name as free text, so a generated id would leave every screen joining on
the string anyway while allowing two rooms to claim the same name. Keying by name removes the
duplicate outright. Renaming a room is therefore not an edit but a new document plus a fan-out
across its children — the same trade the tags collection makes, and rooms are renamed once a
year at most. `UtilsMethods.CLASSROOMS` is the seed list *and* the source for the age banding
in `getClassNameFromDob`, so a child can never be banded into a room no device can select.

**Which room a device is in is not in Firestore.** It lives in SharedPreferences under
`device_room`, because it is a property of the handset rather than of the church or the person
signed in: the crèche phone stays the crèche phone across restarts and sign-outs. A null
selection means "all rooms" and is what the front desk uses. Check-in, collection and today's
register all filter on it; family lookup deliberately does not, because you must be able to
find any family from any handset. Nothing is ever hidden silently — every filtered screen names
the rooms it is not showing, since a helper who cannot see a child needs to know whether the
child is down the corridor or has already gone home.

**Room scoping is not a safeguarding boundary.** It narrows what a handset offers, not what it
is permitted to do: the rules grant staff full access to `children` regardless. A fob scan on a
room handset offers only that room's children — which is the point, since releasing a child who
is still in another room is the mistake worth engineering against — but a *wristband* scan is
honoured whatever the room, because the helper is physically holding that child's band and the
scan is unambiguous.

**Search is client-side.** Firestore cannot do substring matching, and the desk searches by
partial child name, parent name or phone. At roughly 100–300 children the whole collection is a
single cheap read that a snapshot listener keeps live, so filtering in memory gives full
substring search that also works offline. Revisit past a few thousand children — that is when a
`searchTerms` array with `array-contains`, or an external search index, starts to earn its cost.

**Deletes are refused for `attendance` and `tagAssignments`.** They are safeguarding and audit
records. Removing one needs the console or the admin SDK, deliberately.

## Indexes

Single-field indexes are automatic. `firestore.indexes.json` declares the composites:
children by `parentId` + `name`, assignments by `tagId` + `returnedAt` and `parentId` +
`returnedAt`, attendance by `checkInTime`. Deploy with:

```
firebase deploy --only firestore
```

Use exactly that. This project's `firebase.json` uses the *array* form of the `firestore` key so
it can name the database, and against that form `--only firestore:rules` prints "Deploy
complete!" while releasing nothing at all — no "released rules" line, no error, and the old
rules still live. That silent no-op is how a `classrooms` listener ended up denied on a device
running code that had every right to it.

## Bootstrapping

Collections appear on first write. `DemoDataSeeder` creates `parents` and `children`; `tags`,
`tagAssignments` and `attendance` appear on the first real check-in. `staff` is created by hand
in the console — the rules forbid clients from writing it, so a compromised app cannot grant
itself access.
