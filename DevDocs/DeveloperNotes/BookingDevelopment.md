# Booking development

## Database migrations

Follow [Database change guidelines](../../src/main/resources/sqlUpdates/DatabaseChangeGuidelines.md)
for changesets, contexts and fresh/upgrade validation. Add new changesets rather
than editing an applied changeset.

The Booking schema lives in
[`changeLog-rsdev-1187-booking.xml`](../../src/main/resources/sqlUpdates/changeLog-rsdev-1187-booking.xml),
which the [master changelog](../../src/main/resources/sqlUpdates/liquibase-master.xml)
includes once. It creates each Booking table and its Envers history once, in
dependency order, one table per changeset, with its final columns.
`openingHours` stores independent weekday intervals directly. The
resource-access tables precede Booking configuration creation. Keep new
includes after their dependencies. `recurring-changeLog.xml` follows the
application changesets, and `customUpdates-changeLog.xml` remains the final
include.

The Booking changesets are unreleased, so they are still edited in place to
keep each table in its final shape. Liquibase rejects an edited changeset on a
database that already ran it (checksum validation), so reset any development or
feature-branch database that ran an earlier version of these changesets. Moving a
changeset to another file or renaming it also changes its Liquibase identity
(file path, id and author), so the same reset applies.

## Static development seed

The SQL seed runs only in `dev-test` and skips databases that already have Booking data. It
uses reserved IDs and bypasses Envers, so it creates no audit revisions. See its
[changelog](../../src/main/resources/sqlUpdates/changeLog-rsdev-booking-dev-seed.xml) for the
execution guard, and its [original SQL](../../src/main/resources/sqlUpdates/booking-dev-seed.sql)
and [edge-case SQL](../../src/main/resources/sqlUpdates/booking-dev-seed-edge-cases.sql) for fixture values.
The legacy `ResourceAccess` and role rows in the static SQL seed do not grant current Booking access.
## Service-created development fixtures

[`BookingFixturesAppInitialiser`](../../src/main/java/com/researchspace/service/impl/BookingFixturesAppInitialiser.java)
is registered in the `run` profile's
[`TestAppConfig`](../../src/main/java/com/axiope/service/cfg/TestAppConfig.java).
It requires `user1a`, `user2b`, `user3c` and `sysadmin1` and their fixture credentials.
It finds instruments and containers by stable names plus the fixture description,
creates missing inventory through managers, creates or updates configurations
through `BookingConfigurationManager`, and creates events through
`TimeSlotBookingManager`. Booking dates use the following calendar date in
Europe/Berlin, so new examples start in the future even after a late-day startup.
Its stable-key checks prevent duplicate fixtures on repeat startup.

Keep service-created fixtures for data that depends on ownership, sharing,
validation or audit behavior. Raw SQL has to supply those effects itself. See
[the Docker quick start](../../docker/dev/README.md#quick-start) for local setup.

## Catalogue search and SQL fixtures

The static SQL instruments have no parent location because the seed inserts no
`ContainerLocation` rows. Service-created Inventory instruments normally start
on their owner's workbench, although the Booking fixture also creates a
parentless example.

Booking catalogue text search uses database `LIKE` queries rather than a search
index. Its name, description and readable parent-name matching lives in
[`BookingInstrumentQueryDaoHibernate.searchBookingCatalogueTargetIds`](../../src/main/java/com/researchspace/dao/hibernate/BookingInstrumentQueryDaoHibernate.java).
SQL-inserted data therefore does not require reindexing for that search path.
When changing its joins, check parentless instruments as well as located ones.
Path expressions through a parent can introduce implicit inner joins that
exclude parentless rows. The existing
[`InstrumentBookingCatalogueSearchTest`](../../src/test/java/com/researchspace/dao/InstrumentBookingCatalogueSearchTest.java)
checks literal `LIKE` characters.

Inventory's own search uses Hibernate Search instead. It sees SQL-inserted rows
only after reindexing. `rs.indexOnstartup=true` is the deployment default. The
Docker stack disables it unless `RSPACE_INDEX_ON_STARTUP=true`.

## Server strings and problem codes

Booking server strings live in
[`server.booking.json`](../../src/main/webapp/ui/src/modules/common/i18n/locales/en-US/server.booking.json).
REST API v2 problem codes and their messages sit under `errors.booking.*`, and
duration words under `booking.duration.*`. Shared catalogs such as
`server.core.json` hold no Booking keys. `BookingProblemCatalogTest` checks that
each parameterised Booking problem message has a stable `...Title` sibling.

## Permanent user deletion

Permanent user deletion removes live Booking rows through
[`UserDeletionDaoHibernate.table2UserIdColumn`](../../src/main/java/com/researchspace/dao/hibernate/UserDeletionDaoHibernate.java),
keyed by `TimeSlotBooking.requester_id`. Keep that cleanup mapping aligned if the
requester column or table changes. Booking audit history is retained.

## Instrument locking

`InstrumentDao.lockById` flushes pending changes, evicts a cached instrument and uses a
locking HQL entity read to obtain current instrument columns. Eager associations load
without locks. Do not replace this with a pessimistic refresh: Hibernate joins owners,
containers and other eager associations into the locking statement. That can lock an
owner before a batch has acquired all its instrument rows and deadlock against a
single-instrument writer for the same owner. Lock instrument rows in id order before
explicit owner locks. `InstrumentLockConcurrencyIT` pins this interleaving with latches.
