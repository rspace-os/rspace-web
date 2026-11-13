# Security and permissions

This document describes how security and permissions work in RSpace.

## Basics

We use Apache Shiro security library for authentication and
authorisation of resources. Originally we used Spring Security but moved
to Shiro because of ease and simplicity of its instance-based permission
features.

## Apache Shiro

Is configured in `WEB-INF/security.xml`, which defines role based access
to URLs and the various Spring bean integrations. There is some good
documentation in the Shiro project web docs which describes the basics.

Leave `unauthorizedUrl` unset so authenticated users lacking a URL's required
role receive HTTP 403 through the existing `/403.jsp` error page. Unauthenticated
requests still redirect to `/login`. The previous relative value,
`login?error=true`, resolved under nested restricted paths, for example
`/system/x` to `/system/login`, which was denied again and caused a redirect loop.

## Authentication

### Standalone application

Authentication is handled by a filter,
ShiroFormAuthenticationFilterExtension.java that in collaboration with
`ShiroRealm.java`, consults the User entity for username/password match.
Once this information is loaded, it is cached in ehcache second-level
cache and is only reloaded once the cache has expired (or after session
expiry/termination).

The configuration of this caching behaviour is in `ehcache.xml` and
annotations on the User entity class.

New users are persisted in `UserManager#saveUser` and password hashes
generated. Plain text passwords are not stored.

### Password storage

The design and its trade-offs are in
[ADR 0014](../adr/0014-argon2id-password-hashing-and-login-concurrency-limit.md).

- **Encoder.** `RSpacePasswordEncoder` (bean in `SecurityBaseConfig`) wraps
  Spring Security's `DelegatingPasswordEncoder`. Every stored login and
  SSO/Community verification password carries an `{id}` prefix. Only
  three ids are registered:
  - `argon2@rspace_v1`, the default for new passwords: Argon2id,
    m=19456 KiB, t=2, p=1, 16-byte salt, 32-byte hash. The salt is
    inside the encoded value and the `salt` column is null.
  - `argon2-legacy-sha256@rspace_v1`, pre-Argon2 hashes wrapped at rest
    by the Liquibase change `WrapLegacyPasswordHashes_RSDEV894`. Stored
    as `<base64 salt>$<argon2 of Base64(SHA-256(salt || utf8 password))>`,
    with an empty salt for unsalted rows. The SHA-256 is fed to Argon2 as
    the Base64 of its decoded bytes, so the case of the old hex never
    matters. These values are permanent: a check never rewrites them,
    and they change only when the user sets a new password.
  - `bcrypt`, verification passwords set before RSDEV-894, prefixed at
    rest by the Liquibase change
    `PrefixBcryptVerificationPasswords_RSDEV894`. It runs after the
    login wrap, skips values already carrying a registered id, and
    clears (sets to null) and logs at ERROR by username any other
    non-blank value, since that could never verify. This id only
    reads: it never encodes, and `UsernamePasswordCredentialsMatcher`
    refuses it for login passwords. Prefixed values are permanent too;
    new verification passwords are Argon2id.

  An unknown or missing prefix throws `IllegalArgumentException` and the
  check fails closed.
- **Verification.** Shiro login (`ShiroRealm`) and default-realm
  reauthentication (`ReauthenticatorImpl`) both go through
  `UsernamePasswordCredentialsMatcher`, which calls
  `BoundedPasswordVerifier`. Verification password checks
  (`VerificationPasswordValidatorImpl#authenticateVerificationPassword`)
  call the same verifier and share its permits. Only LDAP
  reauthentication, which checks against the directory, skips it. That verifier holds a fair semaphore
  (`login.passwordVerification.maxConcurrent`, default 8) and a
  per-username lock, so one account holds at most one permit. An input
  longer than `User.MAX_PWD_LENGTH` is refused as a wrong password before
  the lock or a permit is taken. A single
  deadline (`login.passwordVerification.waitSeconds`, default 5) covers
  both waits. On timeout it throws `LoginVerificationBusyException`,
  which the login filter and `ReauthenticatorImpl` deliberately do not
  count toward lockout. Callers are told the check was busy, never that
  the password was wrong: `IReauthenticator` returns
  `ReauthenticationResult.BUSY` and the prompts show
  `errors.reauthentication.busy`; the login page and the SSO admin login
  show `errors.login.busy`; `ApiControllerAdvice` answers the OAuth
  password grant with 503 and `Retry-After: waitSeconds` (at least 1), and the grant
  gives back the counted guess (`PasswordGrantGuessLimiter.uncount`).
  `SentinelPasswordCheck.pad` does not swallow the exception, so padded
  unknown names, locked accounts and LDAP-source users get the same busy
  answer as a real account; otherwise a flood would show which names
  exist. Encoding new passwords and the migration are not
  bounded at the encoder. The anonymous routes into `encode()` are
  capped in front of it instead: `SignupController`,
  `ExternalAuthController` (Google sign-up on Community),
  `UserLdapRepoImpl` (LDAP first-login auto-signup) and
  `PasswordResetByEmailHandlerBase` hold a permit from the shared
  `NewPasswordEncodeGate` (`password.anonymousEncode.maxConcurrent`,
  default 4) through the hash and save, and refuse at once when none is
  free, leaving a reset token usable. The reset reply also accepts only a
  token that is unused and unexpired, and `UserManagerImpl` marks it used
  with a conditional update in the same transaction as the password
  change, so two simultaneous submits give one change. Authenticated
  encodes (password change, user creation, imports) are unbounded by
  choice (ADR 0014). The initial verification-password set is serialised
  per user in memory, and a duplicate submission returns success without
  hashing.
- **Busy post-signup login.** Standalone signup logs the new user in
  through the same verifier. A `LoginVerificationBusyException` there does
  not abort signup: `DefaultPostUserCreate` finishes the PI promotion and
  the audit event before rethrowing, and `SignupController` redirects to
  the login page with a message saying the account was created.
- **No writes, no reauthentication lockout.** A password check never
  writes to the `User` row: an earlier version re-encoded legacy hashes on
  login and counted reauthentication failures on the row, and both broke
  callers that held the same row in their own transaction (ADR 0014,
  considered options). Failed reauthentication is not counted toward the
  login-form lockout and has no other per-account rate limit; the
  per-username lock is the only bound, for verification password checks
  too. The one exception is the anonymous OAuth password grant, where
  RSDEV-1546 validates the client before the password and refuses a
  username after `oauth.passwordGrant.maxFailures` wrong guesses within
  `oauth.passwordGrant.failureWindowSeconds` (`PasswordGrantGuessLimiter`);
  its padding for unknown or refused names uses the same
  `SentinelPasswordCheck` as the login page. Signing and witnessing go
  through `IReauthenticator#reauthenticate`. Changing a verification
  password checks the current one through
  `IReauthenticator#reauthenticateWithVerificationPassword`, which applies
  the same busy handling and security logging but never substitutes an
  operating-as sysadmin.

### Browser API tokens

UI OAuth tokens require an active browser session and must match its current
Shiro principal, including the identity selected by Operate As. The username
match ignores case, because usernames are unique ignoring case and an LDAP
principal keeps the directory's casing. They cannot restore an expired session. An API request after browser session expiry sends
the user to login; public document views reload their public URL to restore
anonymous access. An expired token with an active session can be refreshed for
the same user without losing page state. Only GET requests retry automatically;
pending writes fail without replay. API keys and external OAuth clients retain
their stateless authentication behavior.

### Public links and the anonymous guest

A visitor who opens a published document or notebook without a session is signed in as the shared
`rspace anonymous guest` account (`RecordGroupSharing.ANONYMOUS_USER`), so the permission checks
and the image, attachment and comment endpoints the page calls work unchanged.
`AnonymousUserFilter` keeps that session on the public URLs and sends it to the login page from
`/workspace` and the other root pages.

- `PublicDocumentsUtilities.loginAnonymousUser` signs in with
  `AnonymousGuestAuthenticationToken`, which has no credentials and is only built by the server.
  `AnonymousGuestRealm`, registered in every security manager, accepts only that token and always
  signs in the fixed guest username, so public traffic never reaches the password check or its
  limits (ADR 0014). A password login as the guest goes to the password realm like any other.
- Disabling the guest account turns public pages off: the realm refuses the sign-in.
- A new public page must look up its link and answer not found before signing the guest in, as
  `PublicStructuredDocumentController` and `PublicNotebookEditorController` do, so made-up links
  create no guest session.

## Authorization

Authorization is configured at several levels:
1.  Role based access control (RBAC) - User, PI, Community Admin or
    Sysadmin roles
2.  Path based control - resources at given URLs are accessible based on
    role
3.  Permissions - a role encapsulates a set of permissions of what
    actions may be performed in a particular domain, e.g., Create group,
    Create Form, Delete Form
4.  Instance-based permissions - access based on the id or other
    property of an object.
    For example, a user may have 'Read Record' permission but can only
    read his own records and those that are shared with him.

### Roles

A Roles entity table holds information about the 4 roles. A user may
have more than 1 role (e.g., User, PI) but not all combinations should
be used. Each role has a set of permissions associated with it.

### Calculating permissions

Permissions can be associated with a role or an individual user or
group. When deciding whether authorization is permitted, Shiro calls a
method in `ShiroRealm` class, `doGetAuthorizationInfo`. This is cached after
an initial DB load for performance reasons. This loads all permissions
relevant to the user.

These permissions are then matched against the 'query' permission. E.g.,
when creating a group, the permission `GROUP:CREATE` is searched for in
the user's permissions. If user has such a permission, this operation
proceeds, otherwise an AuthorizationException is thrown.

### Permission syntax.

We use a permission syntax derived from Shiro's wildcard permission
syntax.
This takes the form:
```
DOMAIN:ACTION:IDENTIFIER
```

Domains correspond to entity types (Record, Form, Group, etc) defined
in `PermissionDomain.java`.

Actions are operations (Read, Write,Create, Delete) defined in
`PermissionType.java`.

Identifiers is a variable string stating some property. For an
up-to-date list see `ConstrainPermissionResolver` which defines
parsers - e.g., by id, by property (e.g., a date range).

Most of the permission behaviour is defined in the classes in package
`com.axiope.model.permissions` and is intentionally internal to avoid
exposing too much complexity. Key classes include
`ConstraintBasedPermission` (an object representation of the
`DOMAIN:ACTION:IDENTIFIER` structure) and `ConstrainPermissionResolver`
which handles conversions between parsing of permission strings into
objects.

Various adapter classes adapt RSpace entities to the permissions API,
e.g., `GroupPermissionsAdapter`. These allow arbitrary objects to be
compared with user permissions to see if that user is authorised to
access them.

### Using permissions in code

The interface `IPermissionUtils` defines some high-level methods for
checking permissions. E.g., `isPermitted(domainObject, type, subject)`.
Collections, or an `ISearchResults` loaded from the database can also be
filtered by the various filter methods.

These methods provide an abstraction over Shiro's
`SecurityUtils.getSubject().isPermitted` methods.

**Note** Permissions checking is performed in application logic, not in
the DB query. Currently, this can introduce some performance issues if 
a large number of results are returned of which the majority are not 
accessible by the user.

In general, if writing a service level method that accesses or modifies
a resource, we should be checking for permissions, even if this is
configured at the URL path level. If permission check returns false,
it's generally OK to throw an `AuthorisationException`.

#### System-property feature switches

Some features can be switched off by a sysadmin through a system setting,
for example self-service Lab Groups (`self_service_labgroups`) or Project
Groups (`allow_project_groups`).

Hiding a menu entry does not switch a feature off, because a user can
still send the request directly. The controller that performs the action
should check the setting itself, using `SystemPropertyPermissionManager`.

Use the variant of the check that takes the user, so that settings made by
community admins are taken into account as well as the sysadmin's.

When the setting is off, throw an `AuthorizationException`, so that the
attempt is recorded in the security log.

#### Refreshing permissions

Some permissions are dynamic. For example, sharing a record with a user
gives them permission to view that record. Because permissions are
cached, it takes some time for the user to acquire those permissions. To
get round this, there is a method in
`IPermissionUtils,notifyUserOrGroupToRefreshCache`, that if called will
force permissions refresh for that user, even if they are currently
active in the application.
**You only need to call this if writing code that manipulates a user's
permissions** .

### Resource-role permissions

New domain resources that need Owner/Manager-style collaboration can use the generic
resource-access module instead of adding another Shiro wildcard-permission dialect. This does not
replace Shiro: Shiro still authenticates the request and supplies the effective subject and, for
run-as, the originating actor. The resource-role service is the authority for the protected
resource operation.

The protected entity owns a non-null foreign key to one versioned `ResourceAccess` aggregate.
Each resource type registers a `ResourceRoleScheme` and a service-layer
`ProtectedResourceAccess<T, ID>` adapter. A valid scheme has
Owner as its highest role, Manager immediately below Owner, and monotonic capabilities: every
higher role includes every lower role's capabilities. One highest effective role is selected from
direct, active-group, dynamic-audience, and implicit sources; a lower direct role is not a deny.

Each scheme declares the accepted grantee kinds for every role, including Owner and Manager.
Self-removal deletes only the caller's direct
assignment and must preserve the scheme's required persisted roles.

Every aggregate retains at least one persisted Owner assignment. Only the manage-owners capability
can alter that set, so Manager cannot add or remove Owners. Implicit sysadmin access does not count
toward the persisted-Owner invariant. A transaction that replaces access locks the protected
resource and re-resolves the represented subject from current identity, membership, and assignment
state before it mutates. A controller check is not mutation authority.

Collection authorization uses a server-created `ResourceRoleMembershipConstraint`, a trusted query constraint. It restricts list,
count, item, and bulk queries before pagination and uses correlated membership checks that cannot
duplicate rows. Page-level access and capability fields are batch-resolved. Do not expose this
constraint as client query syntax, filter unauthorized rows in memory, or add one permission query
per result. Direct lookup must not reveal an unreadable resource.

The assignment directory matches usernames, individual name parts, and the displayed
first-name/last-name combination. These searches retain the same assignable-principal
scope and literal wildcard escaping used by the shared directory.

Access replacement changes the complete direct-assignment set atomically and checks the
aggregate version for optimistic concurrency. Assignment snapshots retain enough identity text
for audit after a principal is hard-deleted, but snapshots never grant access. Access documents
resolve fixed-audience labels in the reader's locale; audit events retain the stored snapshots. Availability,
disabled-user status, group membership, and effective Owner health are derived from live identity
state. Consequently, required Owner rows may remain while no effective Owner exists; a sysadmin
can locate and repair this state. User and group lifecycle changes do not fan out to rewrite every
resource aggregate or fabricate resource-level audit events.

Disabled users and groups with no enabled members grant no effective access. Hard-deleting a
group sets its assignment's foreign key to null; the retained grantee key and identity snapshot
keep it visible and auditable. An unavailable Owner row still satisfies the persisted-Owner
invariant.

Access audit deltas cover assignment, audience, self-removal, and coordinated ownership changes.
They record both the original actor and represented subject. A no-op replacement emits no delta.

Generic changes must continue to pass a second test-only role scheme whose lower roles have
domain-neutral names. This keeps resource-specific role names and conditions out of the reusable module. A new production adopter also needs a reviewed migration plan for
all existing rows and their previous permission semantics before its schema or registration is
enabled.

For REST registration, see [Resource-role protected collections](RestApiV2QueriesAndAccess.md#resource-role-protected-collections).

## Logging security errors

Security events and exceptions should be logged by a security logger
(defined in `log4j2.xml`). By default, any `AuthorizationExceptions` thrown
out of a controller will be logged correctly using the
`ControllerExceptionHandler` wired into controllers.

## ZAP pull request scans

`.github/workflows/zap-pr.yml` builds each PR's WAR without secrets.
`.github/workflows/zap-pr-scan.yml` then scans it from the default branch, so
changes to the scan take effect only after they merge.

The scan enables production CSRF and CORS settings over the development `csrf.filters.enabled=true` and `api.permissiveCors.enabled=false`
template. Keep them when changing the scan setup.

## Sorting paginated listings

The `orderBy` request parameter on legacy listings is bound straight onto
`PaginationCriteria` and used to be concatenated into HQL or SQL. Each listing
now has a sort enum in `com.researchspace.model.sort` (`UserSort`, `GroupSort`,
`FormSort`, `RecordSort`, `CommunicationSort` and so on). Before database query
construction, the enum's `fromRequest(String)` method resolves the request
string: a blank value gives the listing default and an unknown value throws
`UnknownSortKeyException`. `ControllerExceptionHandler` turns that into HTTP
400 on an ajax request, which is how listings are re-sorted. A full page load
gets the error page with the 500 that `error.jsp` produces for every page
rendering it. DAOs decode the key on entry and build the order clause from a
`switch`, so no request text reaches query construction.

To add a sort key, add a constant to the listing's enum and a `case` to the
DAO's switch. Clients send the bare token (`owner`, `sender`, `fileUsage`), not
a property path. Never read `pgCrit.getOrderBy()` directly in query code: pass
it through the listing's enum first. This is a review rule, not something the
build checks.

In-memory result sorting (`SearchUtils.sortList` and `sortInventoryList`) still
compares the requested key directly. That is safe because the value never
reaches query construction.

## UI notes

There are some JSP tags in the Shiro: and rs: namespaces that can be
used to display/hide UI elements based on role or permissions.
Permissions checking in code should also be done so as to prevent URL
guessing attacks.

## Uploaded file content

A file's name and declared content type come from the client, so neither is
evidence of what the bytes actually are. `MediaFileContentValidator` checks the
content of uploads whose extension claims an image against the type that
extension implies, and `MediaManagerImpl` calls it on both the new-upload and
the new-version path, which every upload passes through.

A rejection is a checked `MediaContentMismatchException`, implemented as a
subclass of `IOException`. Existing file-handling callers can treat it as an I/O
failure, while callers that need to report a precise validation error can catch
the subtype. Nothing has been written at that point, so a caller inside a
transaction can catch it, report the file and carry on without marking the
transaction rollback-only. `MediaManagerImpl` owns and closes the supplied
stream on success, rejection, and detection failure.

Detection reads the leading bytes only, so a valid image with content appended
after it still passes. Treat stored files as untrusted bytes regardless.

Endpoints that serve stored file content should send
`Content-Type` and `X-Content-Type-Options: nosniff` together via
`ResponseHeaders.setContentTypeAndPreventSniffing`, so a response cannot opt out
of sniffing without also declaring the type the browser should honour. This
matters most where bytes are returned inline, without a `Content-Disposition`
header.

### Integration authorization

OAuth callbacks must reject absent or mismatched state before exchanging codes. `BaseOAuth2Controller` generates a random 32-character state in the login session and consumes it on every validation attempt. Provider metadata such as a RAiD server alias stays in the session, separate from the random state. GitHub repository selection uses a session-bound pending token that expires after 15 minutes and is cleared when the user disables the app or removes the last repository. Per-repository credentials remain encrypted in `UserConnection`.

Slack commands require `slack.signing.secret`. `SlackSignatureFilter` authenticates the exact form body before parameter parsing, accepts timestamps within five minutes, and rejects unsigned query parameters. Authorization codes, state, webhook URLs, and tokens must be excluded from request and exception logs.

Slack and Microsoft Teams messages go only to allowlisted webhook origins (RSDEV-1340), set by the deployment properties `slack.webhook.allowed.origins` (default `https://hooks.slack.com`) and `msteams.webhook.allowed.origins` (default `https://*.environment.api.powerplatform.com,https://*.logic.azure.com`). Each entry is `scheme://host[:port]`; a `*.` host matches any subdomain at any depth but not the domain itself, and only one leading `*.` is supported (any other `*`, as in `*.*.example.org` or `a.*.example.org`, stops startup), and must sit below a registrable domain (`*.com`, `*.azurewebsites.net` or a wildcard over an IP address stops startup). An entry whose host `java.net.URI` does not accept as a server host (for example one with an underscore, or a non-ASCII name not written in its `xn--` form) also stops startup, as does an entry with a scheme other than `http` or `https`, an explicit port outside 1–65535, or a path (other than `/`), query, fragment or user info, since the policy checks only the origin and the sender only speaks HTTP. `WebhookDestinationPolicy` rejects URLs with an unlisted scheme, host or port when a Teams webhook is saved and before every send. Wildcard-matched hosts are not resolved or checked for internal addresses: the policy relies on the provider controlling every host in a wildcard zone, which the registrable-domain rule enforces for public suffixes. An exact entry may name an internal relay. Sovereign-cloud Teams hosts are not in the default. The send has a 5 s connect timeout and a 10 s deadline for the whole HTTP exchange, never follows redirects, and closes the response body unread once the status arrives.
