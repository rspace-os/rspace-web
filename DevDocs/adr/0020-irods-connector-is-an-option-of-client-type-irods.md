---
status: accepted
---

# The iRODS connector is an option of client type iRODS, and a sysadmin can change it

An iRODS Institutional File System can be reached through Jargon, the iRODS native protocol, or
through the zone's iRODS HTTP API server.

## Decision

1. Both connectors live under client type iRODS, told apart by the `IRODS_CONNECTOR` client option
   (`HTTP`; blank means Jargon, so rows saved before it existed need no migration). A second client
   type was rejected: every "is this iRODS" rule, the Gallery's Move to iRODS filter and the link
   type stored in documents would have had to learn two values for one kind of store.
2. A sysadmin can change the connector of an existing iRODS file system, in either direction. The
   file system keeps its id, so the filestores on it and the document and Inventory links made
   through them stay. A second file system per zone was rejected: every user would add their
   filestores again and existing links would stay on the old connector.
3. A change that cannot work is refused and the file system keeps its connector: to HTTP from PAM
   passwords, to HTTP with a Search Path of `/` or the zone folder alone, to HTTP while the HTTP
   connector is switched off, and to Jargon with an address where a host is expected. RSpace does
   not rewrite saved paths to make a Search Path fit.
4. A change forgets the iRODS logins RSpace holds for that file system, so every user logs in
   again on the new connector. Carrying a login over was rejected: it would hand passwords from one
   client to the other, and a login that cannot work on the new connector should fail in the login
   dialog, not while the user browses.
5. On edit, a file system cannot change client type into or out of iRODS: an iRODS file system
   changes its connector and nothing else about its type. This also closes the route by which two
   saves (to iRODS with Jargon, then to HTTP) would turn a file system of another type into an
   iRODS HTTP one.
6. The HTTP connector supports one HTTP API version at a time: the version is part of the URL the
   sysadmin enters, and the project announces breaking changes before 1.0.

## Consequences

- A zone that moves to the HTTP API keeps its file system: the sysadmin changes the connector and
  enters the HTTP API URL, and can change back.
- The address shown in link details, in the Move to iRODS dialog and in new exports follows the
  connector. Exports made before a change keep the address they were made with.
- A file system whose Search Path is `/` or the zone folder has to be given a narrower one before
  it can change to HTTP. That is the sysadmin's edit and RSpace does not check it: a saved
  filestore or link path is read as it is when it starts with the Search Path and after the Search
  Path otherwise, so a saved path that does not start with the new Search Path stops pointing at
  its item.
