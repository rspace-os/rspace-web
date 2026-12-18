# Logging

This file describes how and where logging is performed in RSpace.

## Basics

We use log4j2 implementation behind slf4j interface, whose configuration
is in `src/main/resources/log4j2.xml`

## Built-in logging

Several mechanisms are in place to automatically log certain events

### AOP loggers

`ServiceLoggerAspect.java` defines Aspects that will wrap Service or DAO
classes with loggers, that are enabled at various log-levels.
Current loggers include:
- slow service methods
- DB exceptions
- any service method call (at DEBUG level)

### Security Logging

Logs for authentication/authorisation errors are in `SecurityEvents.txt`.

### Incoming requests

These are logged using the interceptor `LoggingInterceptor.java` and
logged to `RSLogs.txt`.

### Audit trail search

Audit events are written to `RSLogs.txt` too, and the audit trail page and the activity API search
those files (`BasicLogQuerySearcher`). Each search streams the selected files and keeps only the
hits up to the end of the requested page; there is no cache of parsed files. `LogFileTracker`
skips rolled files whose audit lines all lie outside the search range. It first reads a rolled
file's first and last lines; if that range, widened by one day on each side, misses the search, the
file is skipped unread. Otherwise it reads the file once for the earliest and latest audit
timestamp and keeps that under the file's identity (inode, length, modification time), so a
rollover does not discard it. A search without date limits therefore reads every rolled file once
after a restart, while a narrow search reads only the files near its range. The one-day margin
covers events appended slightly out of order, the repeated hour when daylight saving time ends
(log timestamps are local time) and small clock steps; an audit line further outside its file's
first/last range is found only once that file has been read in full. The current file is always
read; a rolled file with no audit line with a readable timestamp is never read again once read. A
rolled file that cannot be read (an I/O error, for example wrong permissions) is left out of the
search with a WARN, as before streaming, and every other file is still searched; it is tried again
on the next search.

This relies on rolled files being created by Log4j's rename rollover and not modified afterwards;
deleting old rolled files is fine. A file restored in place with the same inode, length and
modification time is not detected. Malformed audit lines behave as before (an unparseable timestamp
ends the search with the hits found in earlier files; an unknown domain or action fails it), except
that a malformed line which the oid or username filter skips no longer affects the search.

## Basic custom logging

Add `log.info`, `log.warn`, `log.error` statements in code as appropriate.
These will get logged to the console (or `catalina.out` on Tomcat)

Use
```
private static final Logger log = LoggerFactory.getLogger(MyClass.class);
```
to obtain log instances for general logging in any new classes. 
Where LoggerFactory is an `org.slf4j.Logger` instance which should
define an `org.slf4j.Logger` instance.

We're still using log4j under the hood, but by switching to slf4j API
mechanism we can switch implementations (e.g., to logback) more easily
in the future.

A nice thing about slf4j is that you can parameterise messages with {}
placeholders e.g.,

```
log.info(
  "Unauthorised query by user [{}]: to [{}] - {}",
  SecurityUtils.getSubject().getPrincipal(),
  request.getRequestURI(),
  e.getMessage());
```
which reduces the ugly `String` concatenation and means that `Strings`
aren't evaluated unless the level is appropriate.

Since `1.40` we've started using Lombok, which is a library that adds in
boilerplate code; it has an `@Slf4j` annotation, which configures a logger
without requiring code, useful for adding loggers with default behaviour.

Using slf4j API will be useful for any RSpace Java API libraries we
write in the future, since they don't impose a logging implementation on
the client using it.
