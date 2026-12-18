# Booking development

## Unsaved forms and navigation

The app's dirty-navigation provider shows one confirmation when a route change
would discard several drafts. Booking editors register their own dirty state and
any destination that retains the editor. Save and discard actions release only
their own draft before navigating, so another editor can still protect its
changes. The compact booking editor keeps its own close confirmation and keeps
its draft open until a **More options** transfer reaches the full editor.

## Database migrations

Follow [Database change guidelines](../../src/main/resources/sqlUpdates/DatabaseChangeGuidelines.md)
for changesets, contexts and fresh/upgrade validation. Add new changesets rather
than editing an applied changeset.

The Booking schema lives in
[`changeLog-rsdev-1187-booking.xml`](../../src/main/resources/sqlUpdates/changeLog-rsdev-1187-booking.xml),
which the [master changelog](../../src/main/resources/sqlUpdates/liquibase-master.xml)
includes once. It creates each Booking table and its Envers history once, in
dependency order, one table per changeset, with its final settings, display,
lifecycle and event columns. `openingHours` stores independent weekday intervals
directly. Increment units default to `MINUTES` and the singleton starts with a
fifteen-minute increment.

The resource-access tables precede Booking configuration creation. Keep new
includes after their dependencies. `recurring-changeLog.xml` follows the
application changesets, and `customUpdates-changeLog.xml` remains the final
include.

The custom-field index changelog explicitly marks a pre-stack schema change: it
drops the redundant `InventoryEntityField.templateField_id` index after its
composite replacement exists.
The nullable ScheduledMaintenance cutoff remains beside the API mutation work.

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
The seed creates no independent Booking ACLs. It includes one-day increments and
off-grid fifteen-minute starts, and skips occupied fixture IDs.

## Service-created development fixtures

Booking development data comes from
`BookingFixturesAppInitialiser`, defined once in `BaseConfig` and registered with the
startup initialisers in `TestAppConfig` and `ProductionConfig`.
It runs only when `deployment.test.fb.instance=true` and `GlobalInitManager`
identifies the first deployment. The property defaults to `false` and supports
`run`, `prod`, and `prod-test`, including AWS feature-branch deployments using
`prod`. Set it in the instance's external `deployment.properties` or as the JVM
argument `-Ddeployment.test.fb.instance=true`. The fixture users must already
exist with their initial fixture credentials. After checking all required users,
the fixture initializes missing user content and creates only the lab-group
relationship required for `user1a` to be PI of `user2b`, if that relationship is
absent. It does not run the broader developer group setup in production. Existing databases are not reseeded
on restart, even with the flag enabled. After the outer startup transaction
completes successfully and its booking state is cleared, it creates inventory
and booking data in two new transactions. Rollback does not schedule fixtures.
A fixture failure is logged but does not stop startup, and later restarts do not
retry it, so rebuild the database if seeding fails part-way.

`BookingFixturesProductionPermissionsIT` exercises the real production-profile
startup and its viewer permissions. Run it only against a fresh, isolated database
with `liquibase.context=run,dev-test` and `-Drspace.booking.fixture.integration=true`.
The test retains that database rather than running the shared cleanup that removes
seed data.

Sources: [`BaseConfig`](../../src/main/java/com/axiope/service/cfg/BaseConfig.java),
[`TestAppConfig`](../../src/main/java/com/axiope/service/cfg/TestAppConfig.java),
[`ProductionConfig`](../../src/main/java/com/axiope/service/cfg/ProductionConfig.java),
[`BookingFixturesAppInitialiser`](../../src/main/java/com/researchspace/service/impl/BookingFixturesAppInitialiser.java),
[`BookingFixturesProductionPermissionsIT`](../../src/test/java/com/researchspace/service/impl/BookingFixturesProductionPermissionsIT.java).

The initializer is idempotent. It finds fixture users, instruments, and
containers by stable names plus the fixture description, creates missing
objects through inventory managers, creates or updates booking configurations
through `BookingConfigurationManager`, and creates bookings through
`TimeSlotBookingManager`. Booking dates are calculated relative to the current
date at first deployment. The bulk dataset contains 500 instruments and 1,003
events across the next full Monday-to-Sunday week. Three events are named
Aurora, Beacon, and Comet to test Calendar event-name search.

See the annotated fixture catalogue in
[`BookingFixturesAppInitialiser`](../../src/main/java/com/researchspace/service/impl/BookingFixturesAppInitialiser.java)
for the smaller access and scheduling examples. They use the next calendar date, so new bookings
start in the future even if the stack starts late in the day. Bookings that depend on an open
weekday use the first open day on or after the fixture date, because that date floats.

See the [fixture initializer](../../src/main/java/com/researchspace/service/impl/BookingFixturesAppInitialiser.java)
and [Docker quick start](../../docker/dev/README.md#quick-start) for setup.

New service-created configurations inherit current Inventory access. See
[Booking permissions](BookingPermissions.md) for authorization behavior.

Keep service-created fixtures for data that depends on ownership, sharing,
validation or audit behavior. Raw SQL has to supply those effects itself.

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

## Rebuilding development databases

The Booking stack has not been deployed. Its changelogs create the final schema
without historical checksums, increment-schema detection or shared-hours
backfills. Rebuild development databases from the baseline after updating this
stack; do not reuse a database with the earlier Booking changesets applied.

The seed creates its fifteen-minute, one-day and off-grid examples and its
edge cases in one guarded changeset. It skips databases with existing
configurations or occupied fixture IDs.

## Instrument locking

`InstrumentDao.lockById` flushes pending changes, evicts a cached instrument and uses a
locking HQL entity read to obtain current instrument columns. Eager associations load
without locks. Do not replace this with a pessimistic refresh: Hibernate joins owners,
containers and other eager associations into the locking statement. That can lock an
owner before a batch has acquired all its instrument rows and deadlock against a
single-instrument writer for the same owner. Lock instrument rows in id order before
explicit owner locks. `InstrumentLockConcurrencyIT` pins this interleaving with latches.
