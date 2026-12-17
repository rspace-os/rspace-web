---
status: accepted
---

# The iRODS connector is an option of client type iRODS, fixed at creation

An iRODS Institutional File System can be reached through Jargon, the iRODS native protocol, or
through the zone's iRODS HTTP API server.

## Decision

1. Both connectors live under client type iRODS, told apart by the `IRODS_CONNECTOR` client option
   (`HTTP`; blank means Jargon, so rows saved before it existed need no migration). A second client
   type was rejected: every "is this iRODS" rule, the Gallery's Move to iRODS filter and the link
   type stored in documents would have had to learn two values for one kind of store.
2. The connector is chosen when the file system is added and cannot be changed afterwards. The
   address, the login methods (native passwords only on HTTP) and the limits differ between the
   two, and a switch in place would change how links users already made are opened.
3. The HTTP connector supports one HTTP API version at a time: the version is part of the URL the
   sysadmin enters, and the project announces breaking changes before 1.0.

## Consequences

- A zone that moves to the HTTP API is added as a second file system, and its users add their
  filestores again.
- Changing the connector of an existing file system is deliberately left to a later change, which
  will have to say what happens to its filestores and to the document and Inventory links made
  through them, and will rewrite point 2.
