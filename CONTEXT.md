# Context Glossary

The shared, canonical vocabulary for this project. Terms are added as they are
resolved during design. This file is a glossary only — no implementation details.

## Inventory templates

- **Instrument template** — a reusable definition (name + custom fields) from which
  a user creates concrete Instruments. Persisted in the single-table
  `InstrumentEntity` hierarchy under `DTYPE='InstrumentTemplate'`; its sibling
  discriminator is the concrete `Instrument`.
- **Sample template** — the analogous reusable definition for Samples, in the
  `Sample`/`SampleTemplate` hierarchy. The instrument side is being brought to
  behavioural parity with it, not merged into it.
- **Default (system) template** — a template shipped by RSpace itself and made
  readable and duplicable by every user on every deployment, while remaining
  read-only to non-owners. The first such instrument template is named
  `Instrument (PIDINST 1.0)`: its fields map 1-to-1 to the PIDINST/B2INST payload.
  For samples the equivalents are the seeded standard templates (Antibody,
  Bacteria, etc.). A shared built-in sample template has its built-in name and
  belongs to the default templates owner. A template that a user owns with the
  same name is a separate template.
- **Default templates owner** — the single account that owns the default templates.
  All users have full read of (and therefore may duplicate) any template owned by
  this account.
  For samples this account is resolved as the owner of the oldest template row,
  which is safe only because samples are seeded before any user can create one.
  For instruments the account is resolved explicitly as the sysadmin, because
  user-created instrument templates may already predate the default one.
- **Locked template** — a default template that cannot be edited, deleted, or
  transferred by anyone, enforced by a persisted `isEditable=false` flag rather
  than by ownership alone. Editability is a property of templates only: a
  concrete Instrument is never locked, and one created from a locked template is
  an ordinary, fully mutable instrument. Distinct from ordinary non-owner
  read-only access, which merely prevents *other* users from mutating a template
  they do not own.
- **Custom field** — a typed field that is part of a template's definition and is
  stamped onto every record created from that template (for the PIDINST template:
  Owner, Manufacturer, etc.).
- **Extra field** — an ad-hoc field (text, number or link) a user attaches to an
  individual record after creation, outside any template definition.
- **Description (inventory record)** — the free, formatted text (Inventory rich
  text) a user writes about a Sample, Subsample, Container, Instrument or template
  to say what it is. It holds up to 2000 characters counting the formatting markup,
  the same cap as a subsample note. The description of an ELN record and the content
  of an Extra text field are different things and keep their own, shorter cap for now.
- **Inventory rich text** — the formatted text of a Description, subsample note,
  Extra text field or template text field, written in the Inventory text editor.
  When it is displayed, only the formatting that editor offers or keeps from pasted
  text survives: paragraphs, headings, preformatted text, bold, italic, underline,
  strikethrough, superscript, subscript, text and highlight colour, alignment,
  indentation, links (including links that open in a new tab) and bulleted and
  numbered lists. Any other markup or styling is dropped and only its text is kept,
  however the text arrived (typed, API, CSV import, registry import) and whenever it
  was saved: no forms, text or password boxes, buttons, or images, whether as
  elements or as backgrounds. What is stored is not changed.

## Inventory access permissions

- **Access permissions** — the setting on an inventory item (sample, container,
  instrument or template) that says who, besides the owner, may view and edit it.
  Subsamples have none of their own: they follow their sample.
  _Avoid_: sharing, sharing mode, sharing settings
- **Owner's groups** — the default access permission: every member of a group
  the owner belongs to, lab, collaboration or project, has full access. Leaving or
  being removed from the group ends that access.
- **Explicit access list** — the access permission that names the groups, any in
  the system, whose members have full access.
  _Avoid_: whitelist
- **Full read** — read access to the whole of an inventory item. Held by its
  owner, by users its access permissions cover, by a PI or admin over the owner,
  and by every user for a default template. A user with access to an item stored
  in a container also has full read of that container.
- **Limited read** — a cut-down view of an inventory item the user has no full
  read of: a few basic details and none of its contents. It comes from reading
  something that points at the item: a container holding it, an ELN document whose
  List of Materials lists it, for a sample, one of its subsamples, or, for a
  template, a sample made from it. It opens the item but is not enough to link to
  it, duplicate it, transfer it or create a new item from it.
  _Avoid_: "read" on its own when the difference matters; say full read or
  limited read
- **Only the Owner** — the access permission that restricts the item to its owner;
  the PI of a group the owner belongs to keeps read access.
  _Avoid_: private, owner only
- **Ownership control** — the right to transfer an inventory item to another owner
  and to change its access permissions. Held by the owner and by a PI or Lab Admin
  of a group the owner belongs to; never part of the edit access a groupmate gets
  through Owner's groups or an Explicit access list.
  _Avoid_: transfer permission, change-owner permission

## Instrument PID registration (B2INST/PIDINST)

- **PIDINST-mapped field** — a custom field on a concrete Instrument that feeds
  the B2INST/PIDINST and DataCite PIDINST registration metadata because both its
  name (compared case-insensitively, ignoring surrounding whitespace) and its
  declared field type match a field of the default PIDINST template. A field
  matching by name but not by type is ignored. Participation is decided by name+type
  conformance, never by template lineage: any instrument carrying conforming
  fields is mapped, however it was created. The template's field names are the
  canonical spelling of the mapping contract.
- **Documentation-only field** — a field of the default PIDINST template that
  deliberately feeds no registration metadata, existing purely so users can
  record the fact against the instrument. Only the last calibration date is
  documentation-only now: PIDINST's Date vocabulary has no home for it. The
  measurement technique and calibration links were documentation-only until
  they were mapped to RelatedIdentifier entries with a fixed IsDescribedBy
  relation (see ADR 0007); the relation type stored on the link itself still
  never leaves RSpace. A documentation-only field is still an ordinary
  instrument field, so users fill, edit and read it as usual.
- **Legacy auto-filled landing page** — a landing page RSpace itself wrote into
  an instrument's Landing page field, back when saving an instrument filled a
  blank field with the record's own globalId address. RSpace no longer writes
  these, and a blank Landing page now stays blank until a user types a value or
  an identifier is registered. The ones already in the data are recognised by
  their `/globalId/<globalId>` tail and are treated as an empty field wherever
  the field is read: never registered with a provider, since the address needs an
  RSpace sign-in, and replaced by the public landing page when an identifier is
  registered. A user who deliberately types such an address is therefore also
  overridden; that is accepted, because an address needing a sign-in is unfit
  either way.
- **Identity-bound field** — a field whose value names exactly one concrete
  Instrument, so deriving a new record from an existing one must not carry it
  over. The Landing page is identity-bound. Three derivation paths enforce this
  today: duplicating an instrument, duplicating a template, and creating an
  instrument from a template all start the derived record's Landing page blank,
  whether the source value was written by RSpace or typed by a user. It then
  stays blank, on an instrument as on a template, until a user types a value or
  an identifier is registered for it. A value the user supplies directly *on the
  new record itself* (e.g. typed into the creation form, or sent in the creation
  request) is theirs and is kept: it is derivation that discards a landing page,
  never user input. The one value that does *not* count as user input on the new
  record is the source template's own Landing page echoed back unchanged in the
  creation request, which is what a client posting a template's fields verbatim
  sends; it is discarded like any other inherited value, so the guarantee is a
  property of the service rather than of client cooperation. Because the rule
  spans layers, the field is recognised by the same name-and-type test in the
  service layer (`PidinstFields`, shared with the PIDINST mapping) and in the
  Inventory UI (`InstrumentModel.tsx`), and those two must be changed together.
  Both resolve a single field, so a record with two conforming fields has only
  its first treated as identity-bound.
  Three things are deliberately out of RSDEV-1307's scope. Syncing an instrument
  to a newer template version keeps the instrument's existing Landing page
  (correct — it is that instrument's own address) but a Landing page field newly
  added by the sync stays blank until the next ordinary save, because that path
  alone does not run the fill. Creating a *template from an instrument* copies
  the instrument's Landing page into the new template only when the user
  explicitly ticks that field in the create dialog (content is opt-in per field,
  and defaults to off), which still leaves a reusable definition holding one
  instrument's address. And records derived *before* this rule existed are not
  backfilled: they keep their source's Landing page, and will not self-heal,
  because the fill only ever writes into a blank field. A migration was not
  written because a blanket update cannot distinguish an inherited value from
  one the user legitimately typed.
  Finally, the rule keys off the English display label "Landing page". If seeded
  template field labels are ever localised, or a user names the field in another
  language, every derivation path silently stops clearing it.
- **Provider record page** — the registered record's own page on the issuing
  provider, distinct from a citable public URL: it exists from registration
  onwards and may require signing in to that provider, so it is never presented
  as the identifier's public address.
- **Public URL** — the citable address a resolver follows to a PID: the doi.org address
  of a DataCite DOI, the hdl.handle.net address of a B2INST Handle. It is what every place outside
  RSpace links to for an item's PID, an exported document's List of Materials and a
  repository deposit's related material among them, and it exists only while the PID
  resolves: a draft, or a B2INST record still under review, has none, while a retracted
  DataCite DOI keeps it, because retracting hides a DOI from search without stopping it
  resolving. For a B2INST PID that RSpace registered, the identifier RSpace stores is
  the provider's record id, not the Handle, so the public URL is never that value with a
  resolver in front of it. (RSDEV-1536)
  _Avoid_: public link (that is the suffix), DOI link, IGSN link, landing page
- **Public link suffix** — the unguessable random token that names an
  identifier's public landing page. Generated when a new identifier registration
  begins — always before the identifier is created, and before the provider call
  on the path whose payload carries the address — then immutable for the
  identifier's lifetime. Every identifier has one, whichever provider registers
  it. (ADR 0006 records the per-provider ordering and why it differs.)
- **Public landing page** — the page RSpace serves anonymously for a published
  identifier, addressed by the public link suffix
  (`/public/inventory/<suffix>`). Distinct from the instrument's Landing page
  field (a field value on the record), from the provider record page (the
  record's page on the provider's site), and from the record's globalId address
  (which needs an RSpace sign-in). The address exists from the moment
  registration begins; the page itself resolves only once the identifier is
  published.

  The page serves the record *as of the newest revision of the identifier row*,
  for both providers. Two consequences worth knowing. Changes to the identifier
  row itself reach the page without a republish, which B2INST needs because it
  has no republish operation. And because the record snapshot moves with that
  revision, record edits made after publishing become public as soon as anything
  writes the identifier row — the `customFieldsOnPublicPage` toggle, an
  identifier metadata edit, a B2INST status refresh — rather than staying private
  until a deliberate republish. DataCite used to be held at the publication-time
  snapshot instead; that difference was removed deliberately.
- **Updatable identifier state** — an identifier state in which the provider's
  copy of the metadata can be rewritten in place by RSpace. The two providers
  express it from opposite ends. For B2INST it is every state *except*
  `accepted`: an InvenioRDM draft stays writable right up to acceptance, which
  publishes the record and removes the draft, and since `refreshIdentifier`
  stores the community review's status verbatim an identifier can legitimately
  sit in `draft`, `created`, `submitted`, `cancelled`, `declined` or `expired`,
  each with a live draft behind it (verified against b2inst-test.gwdg.de,
  August 2026). For DataCite it is *only* `draft`: a findable DOI is refreshed
  through the existing Republish, which already resends the full current
  metadata (retract then publish), and a retracted (`registered`) DOI is left
  alone by decision rather than because DataCite would refuse it. An accepted
  B2INST record is never updated in place; it would need a whole new
  draft-and-review round.
- **External metadata update** — re-running the usual PIDINST mapping over an
  instrument's current fields and pushing the result to the provider record
  registered for it, so the external record keeps describing the instrument as
  it is today rather than drifting. Triggered by saving an instrument that
  carries an identifier in an updatable identifier state; saving *is* the
  explicit user action, there is no separate "update external PIDINST" button.
  A failed push never blocks or reverts the save: the instrument edit is
  persisted regardless, the identifier's own state is left untouched, and the
  failure is reported on the identifier in the API response, and the web
  interface shows it after a save or a transfer: a provider failure as an error,
  a record frozen by its own state as a notice, and success silently
  (RSDEV-1356). A save reports one toast per identifier; a bulk transfer groups
  them into one alert per kind, because both kinds wait to be dismissed. The
  toast decides by the machine-readable `outcome` (`UPDATED`, `FAILED`,
  `NOT_UPDATABLE`) that travels with the reason, never by the wording of the
  reason itself, and an outcome it does not recognise is reported as a failure
  rather than passed over. Every qualifying save pushes, whether or not a mapped
  field changed, so retrying a failed push is just saving again. An identifier whose state has frozen its
  provider record is reported too, rather than passed over in silence, in a
  message that explains why in words without echoing the provider's own state
  token; an identifier belonging to a provider whose integration is switched
  off is passed over silently, because there is nothing to act on. Saving an
  instrument and transferring one both push. A transfer is told apart from an
  instrument with no identifiers by reading the record, because the response a
  departing owner receives is a limited view that lists none either way; the
  outcome is then reported only to a caller who can still see the identifier.
  Template sync, restore, duplicate and delete do not push, and edits to samples,
  subsamples and containers do not (their draft-DOI metadata still drifts).
  Neither does a *bulk* change of owner run with rollback-on-error: that runs the
  whole batch in one transaction, and pushing from inside it could leave the
  provider holding an owner a later rollback took away. Those instruments drift
  until their next ordinary save, which is the recoverable direction.
  (RSDEV-1251)
- **Registered landing page** — the LandingPage value RSpace sends to a PID
  provider when registering an instrument identifier: the Landing page field
  when it holds an absolute http(s) address the user typed themselves, otherwise
  the identifier's public landing page. A legacy auto-filled landing page is
  never registered — it is a login-walled address, and a landing page is baked into a
  citable PID once a curator accepts — and neither is any value a resolver could
  not follow. When no registrable address exists the property is omitted, a
  missing property being recoverable where a wrong published one is not.

  Registering an instrument identifier also writes that same address into the
  Landing page field whenever the field held no address the user typed, so the
  field afterwards shows exactly what was registered rather than drifting from
  it. A value the user typed is left untouched. The write happens only once the
  provider has accepted the registration, so a failed registration leaves the
  field as it was. Deleting the identifier takes that address back out again,
  leaving the field as empty as it started; here too a value the user typed, and
  an address belonging to another identifier, are left alone.

- **Registered identifier** — an identifier RSpace minted itself through a PID provider
  (DataCite or B2INST). RSpace owns the provider-side record: it pushes metadata to it,
  refreshes its state, publishes, retracts or deletes it, and serves its public landing
  page. Every identifier that existed before Workflow 1 (RSDEV-1033) is a registered
  identifier.
  _Avoid_: RSpace identifier, own identifier, minted identifier (as a noun)
- **Linked identifier** — an identifier that records a PID minted by another party, found
  in a public registry and attached to an Instrument on import. It carries the same
  provider type as a registered identifier and mirrors the state the provider holds, but
  RSpace owns nothing on the provider side: it never pushes metadata to it, never
  refreshes, publishes, retracts or deletes it at the provider, and never serves a public
  landing page for it. It is what makes an Instrument "linked to a PIDINST", and it fills
  the record's single identifier slot, so no new PID can be registered for that Instrument
  while the link stands; removing the link is deleting the identifier in RSpace only.
  _Avoid_: external identifier (ambiguous with *external metadata update*, which is about
  registered identifiers), imported identifier, foreign PID

- **Unlinking** — removing a record's identifier in RSpace and nowhere else, leaving whatever
  the provider holds exactly as it was. It releases the PID, which can then be imported again.
  A user unlinks by deleting the identifier, and trashing an Instrument unlinks whatever it
  carried. Applies to a registered identifier as well as a linked one: there, unlinking is
  *not* the same as deleting the identifier, which also removes it at the provider, and RSpace
  keeps owning a provider record that no longer describes anything of ours. Restoring a trashed
  Instrument does not undo it.
  _Avoid_: detaching, disconnecting, deleting the PID (nothing is deleted at the provider)

- **Public registry** — a PID registry's public search service, reached anonymously and
  read-only at the address the deployment properties give for it: DataCite's REST API
  (api.datacite.org) and B2INST's records API (b2inst.gwdg.de). A PID lookup goes to public
  registries and nowhere else; they exist for every deployment, minting configured or not, and
  a PIDINST provider pointing at a test server does not move the lookup there (ADR 0011).
  _Avoid_: lookup server, search endpoint, provider (that is the minting side), registry host

- **PIDINST provider** — the registry, DataCite or B2INST, that a deployment has configured in
  the Inventory settings with a server, credentials and a prefix or community, to mint and manage
  registered identifiers. At most one is enabled at a time, and *Enabled* governs minting only:
  it does not decide whether a PID lookup or an instrument import is offered (ADR 0011).
  _Avoid_: enabled registry, lookup provider, integration (the settings card's word, too broad)

- **PID lookup** — searching the public registries for instrument records, by free text or by a
  PID, in order to import one. A lookup is anonymous and independent of any PIDINST provider: it
  is offered whether or not one is configured, and goes to the public registry of each registry
  the user has ticked, DataCite, B2INST or both. Hits from both form one list ordered by the
  registry's update time, newest first, up to fifty to a page, each hit naming its registry;
  hits updated at the same moment keep the registry's own order, and a hit without an update
  time stays beside its registry neighbours. A page is a fixed slice of that list, so a hidden
  hit on it leaves the page short and every other page as it is. A lookup needs at least four
  characters, so a query shorter than that is refused rather than answered with most of a
  registry. How free text matches depends on the registry: a B2INST lookup matches a *substring*,
  ignoring case, so part of a name finds the record that carries it however it was typed, while a
  DataCite lookup matches whole indexed words, exactly as a search in DataCite's own portal does.
  Only *public* records are found: a PID whose registration is still in progress, or has been
  declined, is not a lookup result and cannot be imported, because it has no resolvable landing
  page to link to. A pasted PID is a direct lookup at the registry its shape names, a DOI at
  DataCite and a Handle at B2INST, and yields nothing from the other.
  _Avoid_: PIDINST search, DOI search, federated search (the registries are asked side by side,
  not through a middle service), provider search

- **Hidden hit** — a registry result that a PID lookup does not show because RSpace cannot
  import it: a record that is not public, is not an instrument record, or has no PID. It is
  left out of its page, not of the list: it still counts in its registry's own total and still
  holds its place, so the page it belongs to shows fewer than fifty hits and no other page
  changes (RSDEV-1556).
  _Avoid_: dropped hit, filtered record, skipped hit (a *skipped entry* is a related identifier
  the import could not link)

- **Already-linked marker** — the note on a PID lookup hit saying that an Instrument in this
  RSpace already links its PID. Every user sees it, so refusing to import the hit always has
  a stated reason; but it names that Instrument, and leads to it, only for a user who may
  read it, by the same rule that decides whether an Instrument's own page shows its details
  or only its no-access state. Anyone else reads that an instrument they cannot access holds
  the PID, echoing the *No access* link-target state (DevDocs/CONTEXT.md) without sharing its
  rule: that state is stricter, so a viewer with only limited read is named the Instrument
  here and would not be there. An import they attempt is refused in the same terms. The
  link's existence is disclosed; the Instrument's identity is not (RSDEV-1505; ADR 0002's
  principle, recorded for this case as an amendment to ADR 0009).
  _Avoid_: linked-to chip (the chip is only one of the marker's two forms), duplicate warning

- **Instrument import** — creating an Instrument from a PID record found in a public
  registry, which the import names: RSpace fetches the record itself from that registry, fills
  the default PIDINST template's fields from it by the inverse of the PIDINST mapping, and
  attaches a linked identifier for the PID, all in one step. The imported values are ordinary field values afterwards: the user
  edits them like any other, and only the identifier stays tied to the registry.
  The record's two related identifiers that RSpace itself writes at registration, labelled
  Measurement Technique and Calibration, are read back into the matching link fields, but
  an RSpace link can only name an item stored in this same RSpace: an entry whose address
  is this RSpace's own page for an item the importing user can see becomes a real link,
  with the field's own relation (IsDocumentedBy for Measurement technique, IsCalibratedBy
  for Calibration, since the registry's IsDescribedBy is a constant that says nothing) and
  pinned to the same version the address names, if it names one and the item has it; a
  trashed item the user can still see is linked and shows as deleted, as by hand, except a
  trashed notebook, which cannot be linked by hand either. Every other such entry is a
  skipped entry. Nothing about a skipped entry is stored on the instrument (RSDEV-1528).
  _Avoid_: PIDINST import (the PID is imported, the instrument is created), instrument
  lookup (that is the search that precedes it), sync, instrument CSV import (that is the
  CSV import path)

- **Related identifier** — a registry record's pointer to another resource (a manual, a
  dataset, a paper), of which a PIDINST record may carry any number. RSpace writes exactly
  two when it registers an instrument, the addresses of the items its Measurement technique
  and Calibration fields link to (ADR 0007), and reads back only those two, recognised by
  their labels, when it imports a record; the lookup's preview shows the same two before the
  import. Every other related identifier is ignored quietly on import, like any registry
  detail the template has no field for.
  _Avoid_: alternate identifier (a different PIDINST property: the instrument's own local
  ids), linked resource, reference

- **Skipped entry** — a related identifier the import read but could not turn into a link,
  reported to the user in a warning at import time that stays until dismissed, and to an API
  caller alongside the created instrument: the field it was for, why, and its address. There
  are only two reasons. Either the address is not an item's page in this RSpace, worded as
  another server named by its host, whether that server is another RSpace or not at all an
  RSpace, or, when the address has no host or is on this RSpace's own host, as not the
  address of an item in this RSpace; or it points at this RSpace but the item is not
  available to the importing user, which is the one wording for an item they cannot see, an
  item that does not exist, a kind of item links cannot name and a version the item does not
  have, so an import never reveals whether an item, or a version of it, exists (the principle
  of ADR 0002). A server whose
  address has changed since it registered the PID is not recognised as this one; its own
  entries are skipped as another server's.
  _Avoid_: dropped entry, lost link, failed link, unresolved identifier

## Publications

- **Publication** — an ELN document or notebook made viewable without signing
  in, through its publication link. A notebook's publication covers all its
  current and future entries. Every signed-in user can read any publication,
  whichever kind it is.
  _Avoid_: public share
- **Publication link** — the unguessable token that addresses a publication's
  public page; whoever holds it can view the publication. Distinct from the
  Public link suffix of an Inventory identifier.
  _Avoid_: public link, capability URL
- **Internet publication** — a publication made with "Publish on the internet":
  listed on RSpace's public list of published documents and open to search
  engines, so its publication link is no secret.
  _Avoid_: listed publication, public document
- **Link-only publication** — a publication made with "Publish a link": not
  listed, and search engines are told not to index it. RSpace never hands a
  visitor who is not signed in its publication link by Global ID.
  _Avoid_: unlisted publication, private publication

## Record version history

- **Revision** — a single audit row: one recorded change to a record, identified
  by a monotonic audit id. An internal concept. Never shown to users as a number
  and never used in user-facing labels.
- **Version** — the user-facing counter on a record, incremented when a user
  makes a change the product considers significant (for a Gallery item, uploading
  new file content). **Several revisions can share one version**, because not
  every recorded change bumps the counter. Revision and version are therefore not
  interchangeable, and code that treats them as such is wrong.
  A version owns its own content and the metadata describing that content: its
  **filename** (a new version may be a differently named file), its description,
  its size and its modification date. All of those are properties of a version,
  never of the item. Only the item's identity (its id and Global ID) and the
  references made to it are shared across versions.
- **Version history** — the canonical name, in the UI and in code, for the list
  of a record's versions, newest first. Where several revisions share a version,
  the history shows that version once, representing its final state. Named this
  way everywhere even though the ELN workspace's equivalent legacy button is
  labelled "Revisions".
  _Avoid_: revision history, revisions (as a user-facing label)
- **Gallery item** — the user-facing name for a file a user keeps in the Gallery.
  The same thing the API and older code variously call a media file or a gallery
  file.
  _Avoid_: attachment, media record (when addressing users)
- **Local Gallery item** — a Gallery item whose bytes RSpace itself stores. The
  only kind that has a version history, because only these are audited.
- **Filestore item** — a Gallery item that lives on an external store (S3, iRODS,
  Samba, SFTP) and is only referenced by RSpace. Has no version history at all: RSpace
  never recorded its changes and cannot.
- **Pinned version view** — a record displayed as it was at one past version,
  reached by a shareable link and never editable. The version history lists
  versions; a pinned version view shows one. Every record type has one (the ELN
  calls its own the audit view), and each states plainly which version is on
  screen and that it is locked.
  _Avoid_: revision view, historical view, audit view (outside the ELN's own)
- **Item-level reference** — a link or attachment from an ELN document or an
  Inventory item to a Gallery item. References name the item, never one of its
  versions: nothing records the version a reference was made against. So the
  references shown beside a pinned version view are the item's, not that
  version's, and must be worded so no one reads them as the latter.
  _Avoid_: backlink to a version, version reference

## Filestore links

- **Filestore** — a user's named entry point into an Institutional File System,
  reached from the Gallery. Removing a filestore from the Gallery only hides it:
  RSpace keeps it so that Filestore links made through it still resolve. So once
  any user has created a filestore on an Institutional File System, a sysadmin
  can no longer delete that file system, only disable it.
  _Avoid_: File Store, net file store
- **Filestore link** — a reference from the text of an ELN document to a
  Filestore item, a file or a folder. A document may hold several, and one item
  may be linked from many documents. An Inventory item refers to a Filestore
  item differently: through a Link field whose Link target is that item.
  _Avoid_: nfs link, remote file link, netfiles link
- **Linked document** — an ELN document whose current, non-deleted content holds
  a Filestore link to a given item. The Gallery Info panel lists "Linked
  Documents" for local Gallery items and Filestore items alike; for a Filestore
  item the metadata sidecar and the filestores API report the same thing. On a
  file system where each user signs in with their own login, only links made
  through the user's own filestores count, since two logins can see different
  files at one path, and only links whose path the file system opens as the same
  file as the item's, leading slashes included; the same holds for the Inventory
  items linking the item.
  _Avoid_: linking document, referencing document
- **Filestore link index** — RSpace's own record of every Filestore link in
  current document content, kept in step with the documents so that the Linked
  documents of a Filestore item can be answered without reading every document.
  _Avoid_: link table, nfs link table
- **iRODS connector** — how RSpace reaches the iRODS zone behind an
  Institutional File System: **Jargon** (the iRODS native protocol) or **HTTP**
  (the zone's iRODS HTTP API server). A sysadmin chooses it when adding the file
  system and it cannot be changed afterwards.
  _Avoid_: iRODS client (the client type covers both), WebSocket
- **Partial file** — the copy Move to iRODS writes in the destination folder,
  under a temporary name, while a move is in progress. It becomes the moved file
  only once it is complete, and a failed move removes it.
  _Avoid_: temp file, staging file, partial object
- **Metadata sidecar** — the DataCite-style YAML record RSpace composes for the
  files of an S3 folder and can save next to them; the Gallery action that
  creates it is labelled "Generate Data Record". It names, by their Global ID
  page, the folder's Linked documents and the Inventory items whose Link target
  is the folder or one of its files.
  _Avoid_: data record (outside the UI label), sidecar file

## Inventory links

- **Link field** — a field of an Inventory item, either a Custom field of its
  template or an Extra field, that holds one link: a relation type from the
  DataCite vocabulary and a Link target. A template's Link field may restrict
  the relation types and carry a default link for the items created from it.
  _Avoid_: reference field, relation field
- **Link target** — what a Link field points at. Either an RSpace record named
  by its Global ID (an Inventory item or template, an ELN document, a notebook
  or a Local Gallery item), optionally pinned to one of its versions, or a
  Filestore item named by the filestore it is reached through and its path
  there. A Filestore item has no version to pin and cannot be a template's
  default link; only the owner of that filestore can choose it as a target or
  be told its name, while a copy or a transfer of the item keeps the link.
  _Avoid_: linked record (a Filestore item is not a record), link destination

## Internationalization (i18n)

- **Canonical translation catalog** — i18next JSON. The runtime and
  translator-facing catalog format shared by the frontend and the backend's
  `JsonMessageSource`. English (`en-US`) text is authored in the base JSON;
  translated locale JSON is owned by the future translation workflow.
- **Namespace** — a named slice of translations, one per product module
  (`workspace`, `gallery`, `inventory`, `groups`, `dashboard`, `admin`, `apps`,
  `system`, `public`) plus a shared `common`. Loaded independently.
- **Base file** — the English (`en-US`) file for a namespace. The monolingual
  source/template every other locale is translated against. Locale codes are
  region-qualified BCP 47 and hyphenated (`en-US`, `zh-TW`, `zh-HK`) in catalog
  paths and at runtime.
- **Key** — a stable structured dot-notation identifier (`ns:section.name`) that
  names a string independently of its wording. Distinct from the **default
  value** stored in the base catalog.
- **Default value** — the English source string stored in the `en-US` base file.
  Mandatory for every key; copy changes start in the canonical base JSON.
- **ICU MessageFormat** — the message syntax used for all keys (plurals, gender/
  `select`, ordinals, inline number/date formatting).
- **Extraction** — the build step (via `i18next-cli`) that scans code for keys,
  adds missing entries to the `en-US` base files, and identifies unused keys.
  The same catalogs generate the TypeScript key types.
- **Ratchet** — the per-module enforcement progression: a converted module flips
  its `noJsxLiterals` lint rule to `error`, so the gated (fully-converted)
  surface only ever grows.
- **No-orchestration gap** — the period before Weblate is connected. While the
  product is English-only, this gap is invisible: every string falls back to its
  English default.
- **Locale** — a single BCP 47 tag (e.g. `de-DE`) that controls both the UI
  language (which translation catalog renders) and regional formatting (dates,
  numbers). One value, two effects; they are not independently configurable.
- **CSV-export carve-out** — machine-readable CSV exports are always formatted
  as `en-US` regardless of anyone's locale, so downstream parsers never see
  locale-dependent decimal separators or date formats.
- **First day of week** — fixed instance-wide, not part of a user's locale
  choice.
- **Bundled locale** — a locale whose translation catalog ships with the
  release. Only bundled locales can be allowed by a sysadmin.
- **Allowed set** — the sysadmin-chosen subset of bundled locales users may
  pick from. Always contains the instance default; never empty.
- **Instance default** — the locale served when no valid user choice applies,
  including to all anonymous visitors.
- **Effective locale** — the locale actually served: the user's stored choice
  if it is in the allowed set, otherwise the instance default. A stored choice
  outside the allowed set is kept (not erased) and springs back if re-allowed.

## Inventory operations wizard

- **Operation** — a user-initiated Inventory action that consumes one or more
  origin subsamples and usually produces one new Sample parenting N new subsamples
  (a Terminal operation produces none), recording a typed relation link from any new
  records back to the origin(s), and optionally changing an origin's quantity or adding
  a field to it. Named instances: Derive, Cryopreserve, Aliquot, Pool, Revive, Passage,
  Destroy.
- **Terminal operation** — an Operation that creates no new Sample and only acts on its
  Origin(s): it empties the Origin and records the outcome on the Origin itself. Destroy
  is the only instance (it sets the Origin's volume to zero and stamps a disposal date on
  it). _Avoid_: no-output operation, in-place operation.
- **Origin** — the existing subsample(s) selected as input to an Operation. Only
  subsamples are eligible; never a Sample, Container, or Instrument. An Operation
  may decrement or leave unchanged an Origin's quantity (never increase it;
  DevDocs/adr/0011), and may add a field to the Origin (an Origin field).
- **Origin field** — a custom field an Operation adds to an Origin subsample itself
  (as distinct from a field on the Derived Sample), e.g. Destroy's disposal date.
  _Avoid_: origin annotation, in-place field.
- **Derived Sample** — the single new Sample an Operation creates, and the parent
  of every subsample that Operation creates. Distinct from the Origin's own parent
  Sample.
- **Operation field key** — the definition identity a wizard-generated extra field
  carries on the wire (the config's nameKey/fieldNameKey), letting the backend match
  payload fields to the Operation's definition regardless of the user's locale.
  Display names stay free text. _Avoid_: field name matching, label key (that is the
  wizard-input term).
- **Process name** — a label for the kind of process an Operation run represents
  (e.g. "dna extraction"). Every Operation has one: free-text and user-selectable for
  Operations that expose it (Derive), or a fixed value for those that do not
  (Cryopreserve's Process name is "cryopreserve"). It scopes Remembered process
  values and seeds the Derived Sample's name.
- **Template choice** — the user's per-run decision about the Derived Sample's
  template: the Origin's parent Sample's own template (available only when it has
  one), an existing template, or none (ad-hoc). The wizard never creates a template;
  a template-less parent must have one made in a separate step first.
- **Created subsample** — a new subsample produced by an Operation, parented by the
  Derived Sample.
- **Created amount** — the quantity assigned to each Created subsample. Independent
  of the Origin's quantity change (material may be added or removed during the
  operation). Expressed in the chosen template's measurement category when a template
  is selected, otherwise the Origin's.
- **Amount taken** — the quantity removed from an Origin by the Operation (a
  **non-negative** decrement), expressed in the Origin's own measurement category. Zero
  means the Origin is acted on (linked, permission-checked) but not reduced (Passage); a
  Terminal operation (Destroy) takes the Origin's full current quantity, emptying it. It
  must not exceed the Origin's current quantity: over-removal is rejected rather than
  silently clamped. Independent of the Created total (material may be added during the
  operation). For a multi-Origin Operation the value across its Origins is governed by the
  run's **Amount mode** (below).
- **Amount mode** — for a multi-Origin Operation, how the Amount taken is decided across
  its Origins: **Same amount** (one shared value removed from every Origin, the default;
  every Origin must share one measurement category and the value must not exceed the
  smallest), **Take all** (every Origin emptied to zero, independent of the Created amount),
  or **Per subsample** (a separate Amount taken chosen for each Origin, each validated
  against its own quantity). Offered only for Operations that can take multiple Origins;
  single-Origin Operations always use one Amount taken. _Avoid_: pooling mode, split mode.
- **Relation link** — a typed link (a DataCite relation such as IsDerivedFrom,
  IsPartOf, HasPart) held on the Derived Sample and pointing back to the Origin(s).
  Links are one-directional: only the newly created records link to the Origin; the
  Origin's back-references are shown by the existing "items that link to" panel, not
  by a reciprocal link.
- **Operation definition** — the declarative description of one Operation: its
  applicability, wizard inputs, and effects. Authored as data; effects that the
  declarative vocabulary cannot express are supplied by an Operation function
  (below), keeping the definition itself data. Authoritative on both sides of the
  API: the wizard renders and gates from it, and the backend rejects an operation
  request that does not conform to the definition its operation key names.
- **Computed value** — a value an Operation produces at submit by applying an
  Operation function to configured arguments, written into a named input slot that
  the Operation's effect wiring then consumes. Declared in the Operation definition.
  _Avoid_: derived value, custom field.
- **Operation function** — a named pure function held in code (the operation function
  registry), selected by a Computed value and handed resolved argument values; it
  returns a single value. A new computation is a new registry function referenced from
  config, not a new config primitive. _Avoid_: custom function, derived function.
- **Documentation link** — an optional typed link (relation IsDocumentedBy) from
  the Derived Sample to an ELN document, typically a standard operating procedure,
  captured during an Operation's documentation step.
- **Remembered process values** — a per-user, per-Process-name bundle of the values
  a user opted to keep (Template choice, Documentation link, the amounts, and — for a
  multi-Origin Operation — the Amount mode and any per-Origin amounts keyed by Origin
  Global ID). Saved only when the user opts in for that run, and re-applied when that
  Process name is next used; the most-recently-remembered Process name is also pre-filled
  on the next run. When a re-run's remembered values already form a complete, valid
  Operation, the wizard offers to perform it immediately from step one. Replaces the older
  per-item remembered defaults.

## Inventory CSV import

- **CSV import** — creating Inventory items in bulk from CSV files, one file per item type
  (Containers, Samples, Subsamples, Instruments), where each row becomes a new item and each
  column becomes either one of the item's own properties, a link to its parent, or, for Samples
  and Instruments, a template field. Each imported Container, Subsample and Instrument lands in
  the parent container its row names, or else in a new "imported items" container on the Bench,
  and every imported item keeps everything its row gave it.
  _Avoid_: bulk upload, Instrument import (that is the PID registry path)

- **Existing-template import** — a CSV import of Samples or Instruments that creates every
  item from a template the user picks, instead of a new template suggested from the file.
  Every column not converted to an item property must match one of the template's custom
  fields, by position, name and type.
  _Avoid_: template match (that is the check, not the import)

- **Blank column** — a CSV column with no value in any row. In an existing-template import
  it fits a custom field of any type but attachment and leaves that field empty on every item
  (a link field keeps the template's default link, if it has one), unless the field is
  mandatory, which refuses it.
  _Avoid_: empty column, unused column

- **Prevalidation** — the check a CSV import runs on every row of every file before it saves
  anything: the parents a row names must exist and be editable, and the item's own values
  must pass the rules of creating it through the API (a name, the length caps on name and
  description, tag format, quantity, template fields). A row that fails is reported with its
  row number and reason, the whole import is refused, and nothing is created, not even a new
  template. A Subsample row that joins a Sample from the same import is not prevalidated: it
  is checked when that Sample is created, and a failure there rolls the whole import back.
  _Avoid_: validation error (that is one row's outcome, not the step), dry run

## Lab Groups and Project Groups

- **Self-service Lab Group** — a Lab Group a PI creates for themselves from the My RSpace
  menu, becoming its PI and owner, without a sysadmin or community admin creating it for
  them. It can be created only where the "self-service lab groups" setting
  (`self_service_labgroups`) is allowed for that PI. While the setting is denied, RSpace
  refuses to show the creation page and to create such a group, however the request
  arrives, and records the attempt in the security log. A PI may delete their own
  self-service Lab Group at any time, even while the setting is denied; a Lab Group
  created for them by an admin is never deleted this way.
  _Avoid_: cloud group (that is the RSpace Community sign-up flow), PI group

- **Project Group** — a group with no PI that any user can create for collaboration. It
  has at least one Group Owner: its creator by default, or the owners a sysadmin names when
  creating it for others. Owners invite members, make other members owners and may delete
  the group; any member but the last owner may leave. The creator is an owner like any
  other: changed to the User role, they can no longer delete the group. It can be created
  only where the "allow project groups" setting
  (`allow_project_groups`) is allowed for that user, with the same refusal rule as the
  self-service Lab Group; deleting one is not affected by the setting.
  _Avoid_: collaboration group (that is a group of Lab Groups), user group

- **Allowed for a user (setting)** — the state of a sysadmin-controlled setting as it
  applies to one user: allowed when the sysadmin allows it and none of the user's
  communities denies it, or when the sysadmin leaves it denied by default and one of the
  user's communities allows it. A user's communities are those of their Lab Groups plus
  any they administer, so a user in no Lab Group follows the sysadmin value alone. A
  sysadmin denial cannot be lifted by anyone. Hiding a menu entry never stands in for
  this check.
  _Avoid_: enabled (that is the user's own per-app toggle)

- **Lab Group storage usage** — the total size of all files owned by the members of a Lab
  Group, the figure the sysadmin Groups list shows as File Usage. It counts every file of
  each member, not what is shared with the group, so a user in two Lab Groups counts in
  full in both; deleting documents or files in RSpace does not lower it. Project Groups
  and Collaboration Groups have no such figure.
  _Avoid_: group quota, shared storage, group size (that is the member count)

- **Storage alert threshold** — the one size, a whole number of MB, that a sysadmin sets
  for the whole instance and against which every Lab Group's storage usage is checked, on
  a schedule (each day unless the installation changes it) and whenever the threshold is
  saved. Every sysadmin with an enabled account is told once about each Lab Group that
  reaches it, by notification and, unless they have switched notification emails off, by
  email, and not again until that group has dropped below it and reached it again. It
  warns and never blocks; an empty threshold switches the alert off, which is how every
  instance starts.
  _Avoid_: storage limit, quota, size limit

## Content search (Workspace, Inventory and the API)

- **Search term** — one piece of text RSpace matches against a chosen field: everything,
  full text, name, tag, owner, form, a date range or a list of record ids. A simple search
  carries one term; an Advanced search carries several, joined by AND or OR.
  _Avoid_: query (that is the whole request), keyword
- **Minimum search term length** — the number of characters below which RSpace refuses a
  text search term instead of running it, so that one search cannot sweep too much content.
  There is one floor for a system-wide search and another for every other search; both are
  set per deployment by the administrator, by default 5 and 2, and a floor of 0 switches the
  check off. Id and date terms are never measured, nor are tag terms in a system-wide search;
  an owner term always gets the floor for every other search, and an empty term is refused
  whatever the floor.
  It counts characters, not words, which is why CJK deployments lower it: 細胞 (cell) is
  two characters.
  _Avoid_: minimum query length, 5-character rule, search limit
- **System-wide search** — a search run by a system admin, which covers every user's
  content rather than the searcher's own and shared records. It has its own minimum search
  term length, refuses wildcard terms and returns at most 500 results.
  _Avoid_: sysadmin search, admin search, global search (that is the simple "All" search
  anyone runs)

## Runtime configuration

- **Spring profile**: the named wiring a running RSpace starts with. RSpace picks it at
  startup, not at build time, so the profile isn't built into the WAR. `prod` is the
  default and the wiring customers run. `dev` and the other test profiles exist only for the
  JUnit suite.
  _Avoid_: compiled with a profile, run build, prod build

- **Deployment property**: a per-server setting that switches a feature on or off, or
  points it at a fake, for example licence checks, email sending or document conversion. It
  is the one way an environment may differ from production.
  _Avoid_: compile flag, profile switch

- **Liquibase context**: a label selecting which database changesets apply (`run`,
  `dev-test`, `cloud`). Unrelated to Spring profiles, although RSpace once had a Spring
  profile also named `run`.
  _Avoid_: run profile (when the context is meant)

- **Production example content**: the per-user example documents, Notebook and Chemistry
  data sheets supplied on customer servers.
  _Avoid_: default content, seed data

- **Dev example content**: the per-user workspace, gallery and inventory examples used
  for development and testing, including "Full Notebook", "Other Data" and example images.
  _Avoid_: run content, seed data

- **Shared built-ins**: the system-wide forms and sample templates shared by users.
  Dev example content adds to them; neither kind of example content changes or
  removes them.

## Platform configuration

See [Feature flags](DevDocs/DeveloperNotes/FeatureFlags.md) for behavior and the [manifest generator](scripts/generate-feature-flags.ts) for generated artifacts.

| # | Term | Definition |
|---|---|---|
| 1. | Feature Flag | An internal boolean control for rollout, kill switches or temporary changes. |
| 2. | Feature Flag Definition | The identity and default state declared for one flag. |
| 3. | Feature Flag Manifest | The checked-in JSONC source of Feature Flag Definitions. |
| 4. | Feature Flag Baseline | The instance-wide value used when a user has no override. |
| 5. | User Feature Flag Override | A stored per-user value replacing the baseline for that user. |
| 6. | Feature Flag Override Permission | The capability to set one's own Feature Flag overrides. |
| 7. | Feature Flag Resource | The caller-specific REST API v2 representation of a flag. |
| 8. | Retired Feature Flag | A flag removed from the manifest. |
| 9. | Expired Feature Flag | A flag past its declared expiry date. |

## Resource role permissions

See [Security and permissions](DevDocs/DeveloperNotes/SecurityAndPermissions.md#resource-role-permissions) for role semantics.

| # | Term | Definition |
|---|---|---|
| 1. | Role scheme | The roles, ordering, capabilities and assignment rules for one protected resource type. |
| 2. | Role assignment | A direct grant of one role to one grantee for one protected resource. |
| 3. | Grantee | A user, group or dynamic audience receiving a role. |
| 4. | Capability | An action allowed by a role scheme. |
| 5. | Effective role | The highest role resolved from a user's applicable access sources for one resource. |

## Booking

See [Booking](DevDocs/DeveloperNotes/Booking.md) for domain, scheduling and lifecycle contracts.

| # | Term | Definition |
|---|---|---|
| 1. | Booking configuration | The settings that make one Inventory instrument bookable. |
| 2. | Booking configuration state | Whether a configuration is Active or Archived. |
| 3. | Active booking configuration | A configuration available for use when enabled. |
| 4. | Archived booking configuration | A retained configuration unavailable for changes until restored. |
| 5. | Archive a booking configuration | Move a configuration to Archived while retaining its data. |
| 6. | Restore a booking configuration | Move an Archived configuration back to Active. |
| 7. | Permanently delete a booking configuration | Remove a configuration's live data while retaining audit history. |
| 8. | Booking access assignment | A direct Booking role grant for a configuration. |
| 9. | Effective Booking role | The highest Booking role resolved for a user on a configuration. |
| 10. | Booking Owner | The highest Booking role. |
| 11. | Booking Manager | The Booking administration role immediately below Owner. |
| 12. | Booker | The Booking role for creating bookings and managing one's own bookings. |
| 13. | Viewer | The Booking role for reading configuration and calendar details. |
| 14. | Explicit-owner invariant | The requirement for a protected configuration to retain a persisted Owner assignment. |
| 15. | Unavailable Booking role holder | A role holder whose live user or group state grants no effective access. |
| 16. | All users audience | The dynamic audience of user accounts on the RSpace instance. |
| 17. | Default shared with | The instance-wide setting supplying initial Booking access grants. |
| 18. | Leave a booking configuration | Remove one's direct Booking access assignment. |
| 19. | Own-booking access after role loss | Read-only access to one's retained bookings after losing a Booking role. |
| 20. | Booking ownership transfer | The Booking access change accompanying a target Instrument ownership transfer. |
| 21. | Booking access directory | The resource-scoped users and groups selectable for role assignment. |
| 22. | Booking access | Permission to use a Booking configuration and its events. |
| 23. | System administrator Booking access | Implicit Booking Owner access for a system administrator acting as themselves. |
| 24. | Booking identity boundary | The separation between the represented subject and the original audit actor. |
| 25. | Booking defaults | Instance-wide scheduling values copied into a new configuration. |
| 26. | Scheduling policy | The per-configuration rules for valid booking times. |
| 27. | Opening interval | A daily wall-clock period when a booking may occur in the configuration's timezone. |
| 28. | Booking buffer | Unavailable time immediately before or after a confirmed booking. |
| 29. | Maximum booking duration | The per-configuration elapsed-time limit for one booking. |
| 30. | Double-booking | Allowing confirmed booking intervals on the same item to overlap. |
| 31. | Time-slot booking | One persisted reservation for one Booking configuration. |
| 32. | Booking privacy | The visibility of event details to callers reading a Booking calendar. |
| 33. | Half-open booking interval | A time interval including its start and excluding its end. |
| 34. | Booking cancellation | The transition of a booking to the Cancelled state. |

## Booking calendar presentation

See [Booking frontend](DevDocs/DeveloperNotes/BookingFrontend.md) for display timezones and rendering behavior.

| # | Term | Definition |
|---|---|---|
| 1. | Day timeline | A horizontal view of one day in the display timezone. |
| 2. | Wall-clock day | The interval between consecutive local midnights. |
| 3. | Event | A time-bounded booking or blockout shown on a resource's calendar. |
| 4. | Event kind | Whether an event is a booking or a blockout. |
| 5. | Booking event | A reservation displayed in a calendar. |
| 6. | Blockout event | A non-booking event marking a resource unavailable. |
| 7. | Event lane | A horizontal track keeping overlapping timeline events visible. |
| 8. | Calendar card | The visual representation of an event in a calendar. |
| 9. | Expanded calendar card | A calendar-card state exposing additional event details. |
| 10. | Availability window | The interval over which resource availability is summarized. |
| 11. | Availability bar | A visual summary of availability within a window. |
| 12. | Availability state | Whether a section is available, booked, blocked out or both booked and blocked out. |

## Booking availability filters

See [Booking availability](DevDocs/DeveloperNotes/BookingFrontend.md) for filter behavior.

| # | Term | Definition |
|---|---|---|
| 1. | Available now | The current-availability quick filter for items free at the current instant. |
| 2. | Free later today | The current-availability quick filter for items with free time later in today's preferred display interval. |

## Booking calendar subscriptions

See [Booking calendar subscriptions](DevDocs/DeveloperNotes/BookingCalendarSubscriptions.md) for endpoints, tokens and feed behavior.

| # | Term | Definition |
|---|---|---|
| 1. | Bookable-item calendar subscription | One user's revocable, read-only calendar of a Booking configuration's schedule. |
| 2. | Personal booking calendar subscription | One user's revocable, read-only calendar across their bookable items. |
| 3. | Subscription link | The bearer URL for a bookable-item or personal booking calendar subscription. |
| 4. | Calendar cancellation tombstone | A cancelled or deleted calendar event retained with its stable identity and original time range. |
