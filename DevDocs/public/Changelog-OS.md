This document records significant changes to RSpace.
It includes a summary of new features, bugfixes and server-side configuration changes.
The intended audience is on-prem RSpace technical administrators who maintain RSpace.

You can find our official changelog at https://documentation.researchspace.com/article/mx11qvqg0i-changelog

# Unreleased

- RSDEV-1998 export to Figshare uses version 3 of the Figshare API, which Figshare now requires. A failed export shows Figshare's own error message. Users whose export fails after the upgrade should disconnect and reconnect Figshare on the Apps page. Institutions whose Figshare portal has not yet been moved by Figshare to its new item-type metadata cannot export until Figshare has migrated them. Figshare subjects that have sub-categories are no longer offered, because Figshare does not accept them.
- RSDEV-2032 an iRODS Institutional File System can now be reached through the iRODS HTTP API (version 0.7.0) instead of the Jargon library: set the new system setting `irods.http.available` to `ALLOWED` (it is `DENIED` by default), then choose the `HTTP` connector when adding the file system. It needs an iRODS HTTP API server for the zone, reachable over https, and supports native iRODS passwords only. The connector cannot be changed after the file system is added; existing file systems keep using Jargon. The iRODS Search Path must be the zone's home or a folder below it. Files and folders with a `+` in their name or path are listed but cannot be opened with this connector. Files with a single quote in their name or path are listed, but some iRODS HTTP API servers cannot read them, and opening one then says so. With iRODS 4.3.4 or older, files and folders a user can reach only through a group are not shown. Developed with funding from the Digital Research Alliance of Canada.

### Server

- RSDEV-1706, RSDEV-1708 two Liquibase changelogs (five changesets) add `fieldKey` and `displayRule` columns to `InventoryEntityField`, `FieldForm` and their audit tables, and give every existing form field and Inventory template field a key. Sample and instrument fields are not backfilled. The unsaved draft copy of a published form's field gets its original's key, so a form whose new version was in progress at the upgrade can still be edited through the API by GET then PUT

### ELN Features

- RSDEV-1708, RSDEV-1709 conditional field display in Forms: a field can be shown only when a radio or choice field has (or lacks) certain answers. Mandatory applies only while a field is shown, and hidden fields keep their values. Applied in document edit and view, notebooks, document templates, and public documents and notebooks. See [ConditionalFieldDisplay.md](ConditionalFieldDisplay.md)
- RSDEV-1709 new form field editor: fields, options, order and display rules are edited on the form page and saved together with Save and Close, Update or Publish. Each field has its own "Display this field when…" setting. The Add Field and Reorder Fields dialogs are replaced
- RSDEV-1709 a field save from a page that loaded an older field list, for example a second tab, is refused instead of overwriting the newer fields; the editor says "This form was changed elsewhere" and offers Reload
- RSDEV-1709 a radio field shown as a drop-down list in a document starts on an empty "Select an option" choice when it has no value, instead of showing its first option
- RSDEV-1708 the Sign button and the workspace warning ignore mandatory fields hidden by a display rule

### Inventory Features

- RSDEV-1706, RSDEV-1707 conditional field display in sample and instrument templates, with the same rules, per-field "Display this field when…" editor and behaviour as ELN Forms. Applied when creating, editing and viewing samples, subsamples and instruments, and in the Operations wizard

### API

- RSDEV-1706, RSDEV-1708 `fieldKey` and `displayRule` on form fields, document fields and Inventory template, sample and instrument fields; display rules limited to 1,000 distinct values and 32,768 characters; stricter radio and choice option checks on the forms API; a failed form version update returns 422; a form PUT returns the form's fields. See [ApiChangelog.md](ApiChangelog.md)
- RSDEV-1708 document POST and PUT now reject choice field content that names values that are not options, or has an empty value (such as `Yes,`), with 422. This can affect existing API clients: `Yes, No`, with a space after the comma, is now rejected; send `Yes,No`, and write a comma inside an option as `&#44;`. Content left as a GET returned it is still accepted

### Known limitations of conditional field display

- Uploading radio options from a file is not yet available in the new ELN form field editor (RSDEV-1712)
- Inventory CSV export and import do not carry display rules
- Hidden fields keep their values, which remain in exports (ELN PDF, Word, HTML and XML; Inventory CSV) and in API responses
- Inventory extra fields cannot have display rules
- ELN form versions created before the upgrade do not share field keys with each other. This is harmless today, because rules are only ever read within one form version
- A field deleted from an Inventory template but kept in existing samples and instruments is always shown there once they are updated to the latest template version: its rule no longer applies, and if it had one it is no longer mandatory

Because hidden fields keep their values, signing an ELN document (RSDEV-1719) and search (RSDEV-1720) also include hidden values. A notebook can show the autosaved, not yet saved, answers of an entry that someone else is editing, and shows or hides that entry's fields by those answers (RSDEV-1724).

## 2.29.1 2026-12-16

### ELN Features

- RSDEV-2095 the Zwibbler-based sketch and image annotation tool is removed; existing sketches and annotated images still display, but can't be edited

### ELN Bugfix

- RSDEV-2064 stricter checks on dashboard and live notification requests
- RSDEV-2127 stricter checks on encoded characters in request URLs

### Inventory Bugfix

- RSDEV-2064 barcode API limits the generated image size

# 2.29.0 2026-12-08

### Server

Some changes in this release affect existing deployments:

- RSDEV-1513 JavaMelody monitoring (`/monitoring`) is now off by default. To keep using it, set `javamelody.disabled=false` and a login in `javamelody.authorized-users` (see Monitoring in `RSpaceConfiguration.md`). Docker installs should delete the placeholder `javamelody.authorized-users` line from `configs/rspace.env`, whether or not they use monitoring
- RSDEV-1659 on servers with Institutional Filestores configured, the first startup scans the database for existing filestore links, which can take several minutes on large databases
- RSDEV-1735 the Egnyte integration is removed; the `rs.filestore`, `rs.ext.filestore.*` and `egnyte.*` properties can be deleted

### ELN Features

- RSDEV-1659, RSDEV-1661, RSDEV-1662, RSDEV-1663, RSDEV-1664 RSpace now tracks which documents link a filestore file, shown in the Gallery Info panel
- RSDEV-446 lower memory use and faster sharing, moving and deleting in large folders (e.g. Api Inbox, autoshare folders); this should also fix out-of-memory errors seen after many file uploads
- RSDEV-1398 document owners are notified when someone they shared the document with edits it
- RSDEV-1412 sysadmins can batch-create users when a signup code is configured
- RSDEV-1407 users are notified when a PDF export contains no documents
- RSDEV-1657 DSW integration supports DSW 5.0 and later
- RSDEV-543 chemistry files can be dropped onto the Ketcher 'Open' dialog
- RSDEV-1405 FLV videos are offered as a download instead of a broken Flash player
- RSDEV-1433 current Microsoft Edge is now a supported browser
- RSDEV-1864 search indexes rebuilt at startup can be chosen separately, and rebuild progress is logged
- RSDEV-1300, RSDEV-1523 faster Workspace and group pages for large groups
- RSDEV-1734 the String field 'password' option is removed, existing values are shown as plain text

### ELN Bugfix

- RSDEV-1803, RSDEV-1804, RSDEV-1805, RSDEV-1808, RSDEV-1688 tighter permission checks on share settings, stoichiometry tables, equations, sketches and image annotations, and document drafts
- RSDEV-1871, RSDEV-1806, RSDEV-1816, RSDEV-1872 stricter handling of user-entered text, embedded iframes and page scripts
- RSDEV-1877, RSDEV-1834 publishing setting is respected on every public page, and links on public pages open published documents
- RSDEV-1809 user profile information requires login
- RSDEV-1828 global ID lookup of a published document returns links only for documents published on the internet, unless the user is logged in
- RSDEV-1823, RSDEV-1824 PI signup option is ignored when the SSO identity provider disallows it, and group creation only accepts the form's own fields
- RSDEV-1002, RSDEV-1003, RSDEV-1415, RSDEV-1468 fixes around group invitations and their notifications
- RSDEV-1419, RSDEV-1802, PRT-1174 Gallery links are kept when annotating images or cancelling an edit
- RSDEV-1056, RSDEV-1438, RSDEV-1650 fixes for renaming snippets, deleting repaired Gallery files and image captions
- RSDEV-1711, RSDEV-1715, RSDEV-1702, ISSUE-1114 fixes around archive export and import, and user and group import
- RSDEV-1856 repository exports run at the same time by different users no longer swap their credentials
- RSDEV-1391 Zenodo and Digital Commons Data placeholders no longer leak into other repositories' export metadata
- RSDEV-1821, RSDEV-1842 fixes for filestore links to SFTP and SMB files
- RSDEV-1014, RSDEV-1379, RSDEV-1417, RSDEV-1463 fixes around chemistry in PDF export, sketches and chemical uploads
- RSDEV-1026 rejected API document creation no longer leaves an empty document behind
- RSDEV-1670 `/public/version` and `/public/status` return plain text again
- RSDEV-1409 invalid remember-me cookies no longer fill the application log
- RSDEV-1699 long system notifications are stored in full
- RSDEV-1040, RSDEV-1395, RSDEV-1402, RSDEV-1461, RSDEV-1472, RSDEV-1481 smaller fixes in the document editor, notebooks, templates and calendar

### Inventory Features

- RSDEV-1658, RSDEV-1665, RSDEV-1667, RSDEV-1863, RSDEV-1868 Link fields can point to a filestore file
- RSDEV-1320 opening Inventory from a Global ID link shows a clearable Global ID filter
- RSDEV-939 CSV sample import can map a Source column
- RSDEV-1736 faster search on servers with many barcodes
- the 'requestable' property of samples can be batch edited

### Inventory Bugfix

- RSDEV-1611, RSDEV-1612, RSDEV-1779, RSDEV-1771 tighter permission checks on duplicating items, limited-view subsamples, bulk container removal and baskets
- RSDEV-1716, RSDEV-1717 CSV import matches columns by header and reads multi-select cells
- RSDEV-1489, RSDEV-1655, RSDEV-1660 fixes for search actions, bulk delete alerts and Sample Requests on mobile
- RSDEV-1491 text looks the same on every machine, as the Roboto font is now bundled

## 2.28.1 2026-11-24

### ELN Bugfix

- RSDEV-1656 protocols.io import only downloads images from protocols.io hosts
- RSDEV-1666 archive import refuses file paths pointing outside the imported archive
- RSDEV-1731 signup only accepts the fields shown on the signup form

# 2.28.0 2026-11-06

### Server

Some changes in this release affect existing deployments:

- RSDEV-894 passwords are now hashed with Argon2id; on first startup after the upgrade all stored password hashes are re-hashed
- RSDEV-1577 verification passwords (used in SSO setups) are cleared on upgrade; users will be asked to set new ones
- RSDEV-1588 importing archives from a server path now also requires the new `importArchiveFromServer.folder` property

### ELN Features

- RSDEV-1525 integration credentials are now stored encrypted, and masked in the UI
- RSDEV-1553 option to update a document through 'Import from Word' is restored
- RSDEV-1348 archive import now has configurable limits on extracted size and number of files
- ISSUE-1135 minimum search term length is now configurable (e.g. for CJK languages)

### ELN Bugfix

- RSDEV-1333, RSDEV-1617 hardening of user search and autocomplete inputs
- RSDEV-1607 fix Project Group deletion by group owners other than the creator
- RSDEV-1345 self-service group creation is blocked when disabled in settings
- RSDEV-1411 collaboration group members can no longer change group roles
- RSDEV-1172 top navigation bar is no longer printed with documents
- RSDEV-1469 fix S3 download link in export-complete notification
- RSDEV-913 fix long folder trees overlapping in Share dialog
- RSDEV-1375 fix Auditing page errors for non-admin users
- RSDEV-1618 fix List of Materials button hidden behind editor toolbar
- RSDEV-1646 fix DOI shown in failed RAiD update notification
- RSDEV-1619 speed up System -> Users listing and its CSV export

### Inventory Features

- RSDEV-1231, RSDEV-1259 new Operations wizard (aliquot, passage, pool, derive, cryopreserve, revive, destroy)
- RSDEV-1309, RSDEV-1310 new Sample Requests workflow
- RSDEV-1520 changing item access permissions now requires ownership control
- RSDEV-1604 descriptions no longer display embedded forms or external images
- RSDEV-1236 descriptions can now hold up to 2000 characters
- RSDEV-1530 links pinned to a non-existent version are refused, and existing ones flagged
- RSDEV-1518 PIDINST import now searches both DataCite and B2INST registries
- RSDEV-1555 keyboard selection of non-adjacent grid locations
- ISSUE-1214 Access Permissions section is now visible in Instrument details view

### Inventory Bugfix

- RSDEV-1540 instrument owner's email is no longer published on B2INST
- RSDEV-1603, RSDEV-1537, RSDEV-1538 fixes around CSV import of Instruments and Subsamples
- RSDEV-1542, RSDEV-1556, RSDEV-1576 fixes around PIDINST registry search
- RSDEV-1621, RSDEV-1479 fixes for search results and batch edit layout
- RSDEV-1539 fix screen reader labels in search results

# 2.27.0 2026-10-02

### ELN Features

- RSDEV-1514 legacy pagination controls now use Bootstrap styling, consistent with the rest of the UI
- RSDEV-1268 'My RSpace' page now links to the relevant API tutorial

### ELN Bugfix

- ISSUE-1113 fix `PUT /api/v1/documents/{id}` rejecting field updates with 422 for documents whose form had been edited
- ISSUE-1136 fix non-ASCII characters being replaced with '?' in messages sent to Slack and MS Teams
- RSDEV-897 fix a scenario where a document could be moved out of Shared folder into a notebook, through filtered view
- RSDEV-658 fix BioPortal ontologies lookup

### Inventory Features

- RSDEV-1033, RSDEV-1325, RSDEV-1528 instruments can now be created from existing PIDINSTs, through a new 'search and import' panel
- RSDEV-1356, RSDEV-1504, RSDEV-1359 various improvements around PIDINST management, including failed-update notifications, unlinking on instrument deletion, and B2INST-specific form fields

### Inventory Bugfix

- RSDEV-1354 fix for links in Inventory items not being exported or imported correctly
- RSDEV-1505, RSDEV-1522 fixes around PID registry search: permission checks on linked instruments and missing B2INST/DataCite results

# 2.26.0 2026-09-08

### ELN Features

- RSDEV-1341 Evernote App (.enex importer) is now removed

### ELN Bugfix

- RSDEV-1350 in 2.25.0 Gallery UI used to partially reload after some user actions, this is fixed now
- RSDEV-1318 inventory item decrements through List of Materials/Stock Management are now fully recorded in the item's history
- RSDEV-779 fix for Omero App configuration panel
- RSDEV-1328 fix an SQL injection vulnerability in legacy form sorting
- RSDEV-1329 add missing record authorization check to the autosave endpoint
- RSDEV-1332 prevent zip imports from writing outside their temporary directory
- RSDEV-1334 reject empty-password login attempts in LDAP authentication
- RSDEV-1336 close a shell command injection vector in LDAP fallback login

### Inventory Features

- RSDEV-1288 CSV import for Instruments
- RSDEV-1226 changes to barcode scanner UI
- RSDEV-1260 changes to instrument PID registration workflow

### Inventory Bugfix

- RSDEV-1306 fix for sidebar navigation in single-column layout
- RSDEV-1347 fix for instrument info panel layout
- RSDEV-1308 Fieldmark integration should be working again

# 2.25.0 2026-08-19

### Server

RSpace 1.125 requires Tomcat 10. See [Migrating-RSpace-to-Tomcat-10.md](Migrating-RSpace-to-Tomcat-10.md) guide.

### ELN Features

- RSDEV-1250 revision history for Gallery items
- RSDEV-998 S3 Filestore connector can now create metadata sidecar files summarizing content of the folder
- RSDEV-1032 List of Materials can now reference instruments

### ELN Bugfix

- RSDEV-900 fix workspace search sometimes returning empty 'version 0' documents that had no content or valid path
- RSDEV-1144 fix creator/last-modifier metadata on documents created from a shared template (was pointing to the template owner)
- RSDEV-1153 fix broken pagination within PyRAT plugin

### Inventory Features

- RSDEV-1171 revision history for Instruments and Instrument Templates
- RSDEV-1161 added a new default Instrument Template, based on PIDINST schema
- RSDEV-1210 Containers UI now indicates whether a container can store instruments
- RSDEV-1189 Inventory Links now work with Instruments
- RSDEV-1180 new settings menu to configure PIDINST, and creation of PIDINSTs from the UI

### Inventory Bugfix

- RSDEV-1239 fix 'create from Instrument Template' showing all relation types instead of only the allowed ones
- RSDEV-1229 fix minor issues and inconsistencies around custom fields of Instruments and Instrument Templates
- RSDEV-1093 faster Inventory tag-search autocomplete
- RSDEV-1293 fix date picker when creating IGSNs or PIDINSTs
- RSDEV-1237 fix a problem where listing a limited-view item having a preview image could cause a full page reload
- RSINV-507 fix an error popup appearing when viewing an item that was modified by user who was subsequently deleted

# 2.24.0 2026-07-06

### ELN Features

- RSDEV-1102 integration with DMP Assistant
- RSDEV-1024 S3 File System connector supporting folder creation, deletion and moving resources
- RSDEV-1016 API docs migrated from swagger 2.0 to openapi 3.0 format, and from swagger-ui to Scalar

### ELN Bugfix

- RSDEV-1140 fix problem with XML import missing document fields in some circumstances
- RSDEV-992 "mentions" feature in text editor is now more robust (and handles large groups)
- RSDEV-1124 fix problem with CREATE/RENAME audit trail events storing unexpected value for 'name'
- RSDEV-1154 fix MS Teams integration (by supporting Workflows rather than discontinued Webhooks)

### Inventory Features

- RSDEV-1031 'Instruments' and 'Instrument Templates' to allow user manage their/lab's instruments
- RSDEV-1131 new 'item relations' mechanics to allow linking inventory items with each other and with ELN resources
- RSDEV-1141 UI for viewing historical versions of inventory items

# 2.23.0 2026-06-05

### ELN Features

- RSDEV-1109 S3 File System connector supporting upload of Gallery Files and transfer between S3 buckets
- RSDEV-1111 S3 File System configuration supports read/write allowlists, so access can be limited to specific RSpace users
- RSDEV-833 sysadmin user deletion now supports transferring shared templates to sysadmin (this was previously blocking user deletion)
- RSDEV-499 chemistry Ketcher dialog now prompts the user about unsaved changes
- RSDEV-335 replaced Jove App with a more generic 'embed video' text editor plugin

### ELN Bugfix

- RSDEV-1005, RSDEV-1137, RSDEV-1138 various fixes around chemical stoichiometries
- RSDEV-1108, RSDEV-1130 more robust sysadmin user deletion for users with complex stoichiometry content
- RSDEV-1105 adjust sizing of a new RSpace logo in a few places where it was appearing extra large
- ISSUE#567 we switched to new build process for front-end resources, and ant-based script for file renaming is no longer used

### Inventory Bugfix

- RSDEV-1066 more robust check of field name uniqueness when creating items through Inventory API
- RSDEV-1067 more robust checks of sample/subsample units when creating through Inventory API

# 2.22.0 2026-05-08

### ELN Features

- RSDEV-1023, ISSUE#611 New S3 File System connector allows linking to files/folders on S3-compatible storage (AWS S3, Cloudflare, etc.)
- RSDEV-1084 Chemical stoichiometry tables can be now created from scratch (without connection to pre-uploaded reaction file)
- RSDEV-876 Reactants used in a chemical stoichiometry table can now reduce the stock of linked inventory items
- RSDEV-577 Updated chemistry libraries (indigo/Ketcher)
- RSDEV-1087 Galaxy workflow execution data is now included in HTML/PDF and MS Word exports
- RSDEV-1048 New RSpace logo applied across the UI

### ELN Bugfix

- RSDEV-1077, ISSUE#681 Fix a problem with TinyMCE internal link plugin not working correctly
- RSDEV-1081 Fix a problem with exporting archives to Figshare repository (caused by changes to Figshare API)
- RSDEV-1084 Fix for XML export-import not handling chemical stoichiometry tables correctly
- RSDEV-967 Fix sorting by full name on System -> Users page
- RSDEV-1069 'insert from Gallery' dialog no longer closes after clicking on 'Actions' dropdown

# 2.21.0 2026-04-02

### ELN Features

- RSDEV-935 Data Stewardship Wizard integration
- RSDEV-873 Linking stoichiometry items to inventory subsamples
- RSDEV-955 IGSN IDs included in Dataverse export metadata
- RSDEV-296 New Gallery UI now supports Snippet sharing

### ELN Bugfix

- RSDEV-957 Dataverse export now handles transfer of pdf files with spaces in filename
- SUPPORT-529 Fix for problems with opening 'Share' dialog for some historical (pre-2023) documents and notebooks

### Inventory Bugfix

- RSDEV-1042 update Fieldmark integration, so it works with the latest Fieldmark API

# 2.20.0 2026-03-05

### ELN Features

- RSDEV-747 RAiD integration
- RSDEV-202 .ELN export updated to match latest .ELN standard specification
- RSDEV-1035 public API `/forms` endpoint now handles 'showAsPickList' option for creating form fields
- RSDEV-1036 text editor 'Insert Equation' plugin now supports mhchem syntax

### ELN Bugfix

- RSDEV-1020 fix problem with indexing pdf content embedded inside MSOffice docs

# 2.19.0 2026-02-06

### ELN Features

- RSDEV-911 export-import mechanism now supports stoichiometry reactions

### ELN Bugfix

- RSDEV-863 fix problem where change to permission type of shared document was sometimes not saved
- RSDEV-971 fix problems with exporting to Figshare repository (caused by changes in Figshare API)
- ISSUE#521 in public API, links returned by /folders/tree/{id} endpoint now have 'id' parameter applied correctly

### Contributed by open-source community

- ISSUE#478 Dataverse integration support for servers configured with multiple metadata languages (based on contribution from akos326)

# 2.18.0 2026-01-08

### ELN Features

- RSDEV-911 stoichiometry reaction details are now included in PDF/html export
- RSDEV-910 export-import mechanism supports Galaxy workflow execution data

### ELN Bugfix

- RSDEV-938 fix problem with re-importing RSpace documents containing chemical reactions
- RSDEV-807 fix error appearing when opening group profile page by user who is not a group member

### Contributed by open-source community

- ISSUE#542 fix license selection when exporting to Dataverse (based on contribution from akos326)

# 2.17.0 2025-12-05

### ELN Features

- RSDEV-892 reviewed password policy is now consistently applied across the UI
- RSDEV-854 new Apps page panel explaining usage of Jupyter Notebook integration

### ELN Bugfix

- RSDEV-791 fix new Gallery UI error on attempt to save a new filestore pointing to a subfolder of a connected file system
- RSDEV-923 increase size of BaseRecord.acl column, to support sharing with larger number of groups
- RSDEV-903, RSDEV-905 fixes around DMP import and export
- RSDEV-912 fix problem with filestore folder links inserted with new 'Insert from Gallery' dialog

# 2.16.0 2025-11-11

### ELN Features

- RSDEV-762 new UI for 'Share' dialog, which now allows to manage share status of the record
- RSDEV-428 new UI for 'Insert from Gallery' dialog (in document editor)
- RSDEV-756 server-configured custom links now appear in 'help' button, to stay available on pages that don't display footer
- RSDEV-773 snippets can be previewed in the new Gallery UI
- RSDEV-898 document/notebook view allows browsing content of attached .ipynb files (Jupyter Notebooks)  

### ELN Bugfix

- RSDEV-895 fix problem with opening notebook if location of that notebook cannot be easily inferred
- PRT-1007 fix problem with opening shared notebook entry by the group's PI
- RSDEV-804 protocols.io import is fixed for Workspace and in document editor
- RSDEV-860 snippets shared with Lab Group can be navigated through new Gallery UI

### Inventory Features

- RSDEV-821 default search now looks for an exact match OR the first portion of a string
- RSDEV-464 more consistent use of custom axis labels in grid containers

# 2.15.0 2025-10-10

### ELN Features

- RSDEV-689 stoichiometry calculations for chemical reaction files
- RSDEV-563 saving/displaying more data for imported DMPs
- RSDEV-777 update icons for MS Office attachments

### ELN Bugfix

- RSDEV-835 fix problem with 'incorrect sharing status' popup showing up when navigating Shared -> ProjectGroups folder
- RSDEV-755 fix problem with new version of document attachment not having its content indexed
- RSDEV-813 fix problem with multiple tags of ELN document being combined into one after duplicating that document
- RSDEV-765 fix problem with PI being unable to create doc inside shared notebook owned by the group member
- RSDEV-819 when navigating to shared notebook, the 'CREATE' button was sometimes shown, or hidden, incorrectly
- RSDEV-840 fix problem with transferring some shared forms to sysadmin during user deletion
- ISSUE#475 fix problem with tinymce toolbar sometimes disappearing after customization

### Inventory Features

- RSDEV-864 applying accented UI theme
- RSDEV-826 reduced JS bundle size

# 2.14.0 2025-09-08

### ELN Features

- RSDEV-776 Fieldmark integration using latest Fieldmark API
- RSDEV-794 better error handling for DMPTool integration

### ELN Bugfix

- RSDEV-796 block scenarios where PI/LabAdmin could accidentally move shared records out Shared folder

# 2.13.0 2025-08-11

### ELN Features

- RSDEV-639 new integration with Galaxy platform
- RSDEV-701 new "About RSpace" page
- RSDEV-558 better ordering of subgallery icons on the new Gallery page
- RSDEV-734 generic skip-to-content button (for keyboard navigation)

### ELN Bugfix

- RSDEV-775 fix problem with moving document into owned shared notebook

### Inventory Features

- RSDEV-520 Fieldmark integration can now link imported data with pre-registered IGSN IDs

### Inventory Bugfix

- RSDEV-761 fix problem with duplicated network calls when navigating Inventory sections

# 2.12.0 2025-07-15

### ELN Features

- RSDEV-681 new integration with PubChem, can be used by users who enabled 'Chemistry' App
- RSDEV-644 incoming messages count is added to Navbar, so it can be accessed from every page
- RSDEV-691 users can now trigger document creation inside shared notebooks
- RSDEV-684 chemical search dialog explains that only searching for a single molecule is supported

### ELN Bugfix

- RSDEV-729, RSDEV-733 performance fixes around opening notebooks, and navigating between notebook entries

### Inventory Features

- RSDEV-631 pre-created IGSN IDs can be now linked with CSV import

### Inventory Bugfix

- RSDEV-694 fix problem with Container tags not being saved during CSV import
- RSDEV-709 fix problem with 'previous location' column

### Contributed by open-source community

- ISSUE#232 align RSpace API and UI when retrieving audit trail events (contributed by richarda23)

# 2.11.0 2025-06-06

### ELN Features

- RSDEV-653 new System Setting for enabling/disabling OAuth authentication for RSpace API
- RSDEV-664 extended logging around usage of RSpace API, including new 'ApiEvents' file that tracks RSpace API interactions

### ELN Bugfix

- RSDEV-649 fix problem with 'delete notifications' action being very slow in some scenarios

### Inventory Features

- RSDEV-687 new "Identifiers" page for managing IGSN IDs, openable with button on Inventory sidebar
- RSDEV-676 clearly marking "Name" as a required field when creating a new Sample

# 2.10.0 2025-05-13

### ELN Features

- RSDEV-268 reordered setting on System -> Configuration page
- RSDEV-242 allow PIs to move shared documents into shared notebooks

### ELN Bugfix

- RSDEV-641 prevent user from inadvertently creating notebooks more than once
- RSDEV-595, RSDEV-606, RSDEV-665 various fixes around chemistry files processing and chemical search

### Inventory Features

- RSDEV-636 allow printing two copies of each barcode (raffle-book style) with a label printer

# 2.9.0 2025-04-10

### ELN Features

- RSDEV-438 (also #230) creation of documents/notebooks can be now triggered from within Shared folder
- RSDEV-394 various improvements around breadcrumbs displayed on new Gallery page

### ELN Bugfix

- RSDEV-613 fix rare problem where duplication of document that is shared into notebook could result in copy being added to the notebook
- RSDEV-549 disable spellcheck on various text fields
- RSDEV-619 fix link to 3rd party 'Buffer Calculator'

# 2.8.0 2025-03-07

### ELN Features

- RSDEV-508 new Gallery supports viewing of .dna files through SnapGene integration
- RSDEV-487 group invitation email updated with links that allow todirectly Accept/Decline the invitation
- RSDEV-557, ISSUE#227 'Usage' column on System -> Users listing is formatted as number in CSV export

### ELN Bugfix

- RSDEV-527 fix problems with exporting to repository when DMPonline integration was enabled
- RSDEV-528 fix problem with DMP from dmptool not being updated with a link to exported RSpace archive
- RSDEV-507 add scrolling to List of Materials selector
- RSDEV-557 fix rare UI problem where after period of inactivity user was navigated to a page with printout of json data

# 2.7.0 2025-02-11

### ELN Features

- RSDEV-451 new Gallery UI is now a default option (old Gallery still available at /oldGallery)
- RSDEV-297 new Gallery supporting URL-encoded paths
- RSDEV-423 new Navigation UI (replacing "tabs" on the top of page)
- RSDEV-435 PyRAT integration now supports connecting to multiple PyRAT servers (note: requires deployment property change, check the 1.106-to-1.107 changelog)
- RSDEV-347 attachments in restored documents are now clearly marked as historical versions
- RSDEV-362 persisting columns selection on System -> Users page 

### ELN Bugfix

- RSDEV-455 GitHub integration now recognize default branch (rather than returning 404)
- RSDEV-488 fix problem with public API /folder/tree endpoint returning 500 in some cases
- PRT-872: fix handling of oauth token after RSpace identity is changed within SSO session

### Contributed by open-source community

- #39 iRODS file system setup UX (contributed by ll4strw)
- #111 additional iRODS client/server negotiation policy configuration (contributed by ll4strw)

# 2.6.0 2025-01-10

### ELN Features

- RSDEV-359 DMPOnline integration with new oauth authentication flow
- RSDEV-445 improved performance of sharing/autosharing with group(s) having a lot of users

### ELN Bugfix

- RSDEV-425 more robust permission checks when sharing, to stop the possibility of sharing with unrelated users/groups

### Inventory Features

- RSDEV-294, RSDEV-342, RSDEV-434 various updates to 'Browse Gallery' dialog, including new 'Filestores' section

# 2.5.0 2024-12-06

### ELN Features

- RSDEV-274 new Workspace action to batch-compare ELN documents, with optional CSV export

### ELN Bugfix

- RSDEV-425 update OneDrive integration to make it work with latest OneDrive API
- RSDEV-418 fix delivery of notifications for some types of PDF export problems
- RSDEV-411 fix problem with PDF export of documents having html-entity char sequence in document name

### Inventory Features

- RSDEV-372, #193 Fieldmark integration
- RSDEV-339, RSDEV-388, RSDEV-391 new actions and improvements in 'Browse Gallery' dialog

# 2.4.0 2024-11-01

### ELN Features

- RSDEV-284 RSpace can be now deployed in Single-Sign On environment using 'OpenID Connect' protocol
- RSDEV-163 separate deployment properties for analytics and live chat, to allow using support chat without passing analytics data
- RSDEV-378 Apps page describes RSpace integration provided by ascenscia.ai

### ELN Bugfix

- RSDEV-145 XML/HTML export now reports more errors
- RSDEV-344 'move' action in RSpace Gallery now works correctly for folders having non-unique name
- RSDEV-357 more robust support for special characters when using filters on some dialogs

### Inventory Features

- RSDEV-314 User can now create/add new subsamples to an existing Sample
- RSDEV-373 'Gallery' dialog has a pagination mechanism now
- RSDEV-381 'Gallery' dialog supports new 'open' and 'preview' actions
- RSDEV-345 text editor is now displayed inlined, rather than floating

# 2.3.0 2024-09-30

### ELN Features

- RSDEV-267 when sysadmin deletes a user who created shared forms, transfer the forms to sysadmin
- RSDEV-310 users' API keys are now stored hashed on the database, and only displayed plaintext immediately after creation

### Inventory Features

- RSDEV-174 Gallery files can be now attached to Inventory items
- RSDEV-292 new API endpoint for retrieving images/thumbnails by their contentsHash, for better performance
- RSDEV-308 UX improvements around subsample deletion
- RSDEV-340 persisting more of UI state, e.g. single-column toggle

# 2.2.0 2024-08-30

### ELN Features

- RSDEV-221 integration with Digital Commons Data repository
- RSDEV-224 minor visual fixes to Auditing page

### Inventory Features

- RSDEV-257 when deleting a Sample user can decide to force-delete all Subsamples regardless of their location
- RSDEV-304, RSDEV-306, RSDEV-307 more UI/UX changes when displaying Samples that contain just one Subsample

### Inventory Bugfix

- RSDEV-326 more robust validation of Sample date/time fields

## 2.1.1 2024-08-01

### ELN Features

- RSDEV-258 reactivated Google Drive integration
- RSDEV-301, RSDEV-302 enhancements to table inserted with PyRAT integration

### ELN Bugfix
- it should no longer be possible for sysadmin to see user's API key (https://github.com/rspace-os/rspace-web/issues/73)

# 2.1.0 2024-07-26

### ELN Features

- improved performance of API document search, and of Workspace UI 'View All' listing
- mentions feature in document editor ('@') now shows longer list of users

### ELN Bugfix

- RSDEV-240 PDF export now correctly handle option about restarting page numbering for each document
- RSDEV-273 sysadmin 'delete user' action is now enabled only if the functionality is enabled in deployment properties

### Inventory Features

- RSDEV-260 sample views include details about subsamples
- RSDEV-81, RSDEV-279, RSDEV-282 various UI/UX changes when displaying samples that contain just one subsample
- RSDEV-280 when sample deletion is blocked due to subsamples being in container, list details of these subsamples

Additionally: all rspace-os dependencies required for building 2.1.0 version are now available through jitpack.io.

# 2.0.0 2024-06-26

- first public release of open-source RSpace

# 2.0.0-RC2 2024-06-25

- all project dependencies updated to versions available at https://github.com/rspace-os/ repos

# 2.0.0-RC1 2024-06-04

- private pre-release of open-source codebase of rspace-web project 
