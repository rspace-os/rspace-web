This was done in the context of RSPAC-2660

There are actions which will run only once (when an RSpace instance is first created) and others that will run on app
startup. I needed a class to update the user's default folder structure for existing RSpace instances in order to give
all users new folders for sharing snippets. My class has to call

```
groupManager.createSharedCommunalGroupFolders
```

The purpose of this is to create a <groupname>_snippets_shared folder for each group.

### 1. The snippets shared folder that belongs to a group:

(The update mechanism runs on EVERY app startup)
See:

```
GroupSharedSnippetsFolderAppInitialiser
```

This is then made a bean in BaseConfig under the name of

```
sharedSnippetsFolderCreator()
```

ProductionConfig (prod profile) and TestAppConfig (legacy run profile, NOT IN TESTS!) now add this to a
list of inits - see

```
GlobalInitManager.setApplicationInitialisors() 
```

For tests that startup a Spring container, RSDevConfig (dev profile) sets up
GlobalInitManager.setApplicationInitialisors() AND IT DOES NOT populate with the same list of beans that the real config
classes do. (It does not add GroupSharedSnippetsFolderAppInitialiser)

There are two automated tests for app startup, ProdConfigWiringTest and RunConfigWiringTestIT. Each boots a Spring
context for its own profile, so each needs its own surefire execution. Otherwise several Spring containers run at once
and their beans clash. Booting the prod context also seeds built-in forms and other content that nothing removes, so
ProdConfigWiringTest must not run in default-test: it would break tests such as FormDaoTest that count forms. The pom
excludes it from default-test and runs it in the unit-tests-production execution, a separate JVM that starts after
default-test. It excludes RunConfigWiringTestIT from the standard integration run, because the other tests there use the
dev profile, and runs it in integration-tests-run. The executions look like this:

```
<execution> <!-- separate execution for 'prod' profile tests -->
						<id>unit-tests-production</id>
						<phase>test</phase>
						<goals>
							<goal>test</goal>
						</goals>
						<configuration>
							<skip>${skipUnitTests}</skip>
							<includes>
								<include>**/ProdConfigWiringTest.java</include>
							</includes>
						</configuration>
					</execution>
					<execution> <!-- for 'dev' profile IT tests -->
						<id>integration-tests</id>
						<phase>integration-test</phase>
						<goals>
							<goal>test</goal>
						</goals>
						<configuration>
							<includes>
								<include>**/*IT.java</include>
							</includes>
							<excludes>
								<!-- run/prod tests  -->
								<exclude>**/RunConfigWiringTestIT.java</exclude>
								<exclude>**/SysAdminConfigControllerMVCIT.java</exclude>
								<exclude>**/SysAdminSupportControllerMVCIT.java</exclude>
								<!-- other problematic tests -->
								<exclude>**/ExportApiControllerMVCIT.java</exclude>
							</excludes>
						</configuration>
					</execution>
					<execution> <!-- for 'run' profile IT tests -->
						<id>integration-tests-run</id>
						<phase>integration-test</phase>
						<goals>
							<goal>test</goal>
						</goals>
						<configuration>
							<includes>
								<include>**/RunConfigWiringTestIT.java</include>
								<include>**/SysAdminConfigControllerMVCIT.java</include>
								<include>**/SysAdminSupportControllerMVCIT.java</include>
							</includes>
						</configuration>
					</execution>
```

ProdConfigWiringTest and RunConfigWiringTestIT use the 'prod' and 'run' profiles, so they can test the real set of
initialiser beans that run on a real app start, such as GroupSharedSnippetsFolderAppInitialiser. `-Dfast=true` skips
ProdConfigWiringTest.

Both classes need a disposable database. Booting a context runs the startup initialisers and leaves their data behind,
and RunConfigWiringTestIT also empties every group's shared snippet ACL. A separate execution does not provide that
database. When -Djdbc.url is set, as in CI and Jenkins, it is used as is and nothing is started for you. Never point it
at a database you want to keep. Without -Djdbc.url, the tests start a throwaway MariaDB in Docker.

Keep data-changing checks out of ProdConfigWiringTest, because its job is to check the wiring and not to change data.
GroupManagerTest tests the shared snippet folder migration and rolls back.

GroupSharedSnippetsFolderAppInitialiser is not present in the test context on App startup for the non Integration unit
tests that use the 'dev' profile - this is compensated by the MockFolderStructure class which actually explicitly
calls :

```
DefaultUserFolderCreator folderCreator = new DefaultUserFolderCreator(rfac, permFac, folderDao, utils, folderManagerMock);
return folderCreator.initStandardFolderStructure(subject, root);
```

Lifecycle:
Note that GroupSharedSnippetsFolderAppInitialiser extends

```
AbstractAppInitializor
```

and this has a hook

```
onAppStartup
```

which runs on every startup. NOTE: it also has a hook that runs only once:

```
onInitialAppDeployment
```

### 2. The default set of folders given to a user

The class DefaultUserFolderCreator sets up user folders. I want new folders for each user that will hold shared snippets
and I then want the snippets_shared_labgroup folder to add the <groupname>_snippets_shared created by
GroupSharedSnippetsFolderAppInitialiser as a child.

DefaultUserFolderCreator will run on FIRST time an RSpace runs: (use new db profile to see this in action locally).
However, there are also 14 Classes which call the init() method of

```
AbstractContentInitializer
```

that in turn goes on to call DefaultUserFolderCreator.

DefaultUserFolderCreator is registered as a Bean in BaseConfig as

```
userContentCreator()
```

And then called in AbstractContentInitializer init()

```
folders = userContentCreator.initStandardFolderStructure(user, rootForUser);
```

There are two concrete classes for which extends AbstractContentInitializer,

```
ProdContentInitializerManager
```

and

```
ContentInitializerForDevRunManager
```

`ContentInitializerForDevRunManager` is the `contentInitializer` bean under the `run` and `dev` profiles.
Under `prod`, `ProductionConfig` defines the bean. It is `ProdContentInitializerManager` by default, which is what
customers get. Set `rs.dev.seedData=true` in `deployments/dev/deployment.properties` and restart the app to use
`ContentInitializerForDevRunManager` under `prod` instead. AWS instances deployed from a branch also run `prod`.

With `rs.dev.seedData=true`, new users get dev example content. At startup, `SampleTemplateAppInitialiser` creates
each missing shared form and sample template by name before the server accepts user requests. When that succeeds, two
users seeded at the same moment never create a shared form or template. The production built-in forms come first.
RSpace reuses an existing `Experiment` form, and a missing one becomes the production form. Users seeded at startup
before `SampleTemplateAppInitialiser` runs create the forms and run's three sample templates themselves, and
`SampleTemplateAppInitialiser` then adds the other templates. Users seeded after startup only read them.
These are the forms and templates:

- Forms: Basic Document, Experiment, Selenium, Lab Protocol, rtPCR and ELISA.
- Sample templates: Sample, Complex Sample Template, ComplexTemplate2, Antibody, Bacteria, FFPE tissue and Synthetic Wax.

The startup check counts a form only when it is shared with everyone, and a template only when the default templates
owner owns it. A private form or a personal template with a built-in's name doesn't stop RSpace creating the shared
copy.

If startup creation fails, `SampleTemplateAppInitialiser` logs the exception with its stack trace, and all of its work
is rolled back, including the default sample templates. A database error there usually stops the server from starting.
With the flag on, if startup creation is skipped (`startup.skip.inventory.template.creation`, set only by the `prod`
test configuration) or fails without stopping the server, user seeding creates all the forms only when there is no
Basic Document form, and Sample, Complex Sample Template and ComplexTemplate2 only when there are no sample templates.
Only startup creates Antibody, Bacteria, FFPE tissue and Synthetic Wax. If several users are seeded at the same moment
on a database with no forms or templates, at most one of them keeps the ones it creates, and seeding fails for the
others. On a database that already has forms or templates, for example one first seeded with the flag off, nothing
creates a missing form or template that seeding needs, and seeding fails with an error that points to the startup log.
A user whose seeding fails is seeded again at their next login.

The flag doesn't change how `run` looks up templates. With the flag off or under `run`, users who log in for the first
time at the same moment, on a database with no forms and no startup seeding, each create the forms and sample
templates, which leaves duplicates. This happened before the flag existed.

You can set the flag before or after the first user is created. Turning it off later leaves the shared built-ins in
place. The flag changes only users that RSpace seeds after the restart. RSpace seeds a user once, when the user's
Workspace is empty.

At each startup with the flag on, RSpace creates any shared built-in it can't find by name, so a deleted or renamed
built-in gets a new copy. It doesn't change a built-in that still has its name, such as an unpublished form or a form
whose fields someone edited. A database that `run` created therefore keeps its Experiment form without a Date field.

ProdContentInitializerManager is tested by the Integration test:

```
ProdContentInitializerTestIT
```

Therefore we do have tests for our DefaultUserFolderCreator being used in an initial app startup (ie - only the very
first time).

The AbstractContentInitializer init method if called in 14 places!! One of these is a post login hook:
PostLoginHandlerImpl

```
private InitializedContent initializeUserContent(User user) {
   if (!user.isContentInitialized()) {
      return contentInitializer.init(user.getId());
   }
   return null;
}
```

However, the above is only ever called on FIRST user login.

I decided to add my update mechanism for user content into PostLoginHandlerImpl on EVERY user login: because the updates
need to done AS the user and I did not want to slow down RSpace startup any further by having to list all Groups and
users as sysadmin and then login as each user to do the updates. See below for the update mechanism

### A Mechanism to update user content for existing users

I created the new class

```
UserContentUpdater
```

Note that new content added here for existing users should ALSO be created in DefaultUserFolderCreator. In
UserContentUpdater there will be checks to ensure that the content is only created if it does not already exist, whereas
in DefaultUserFolderCreator the content is created inside an action that only ever runs on first startup of an RSpace
instance and therefore does no checking to see if the folders are needed. To date, UserContentUpdater is called in
PostLoginHandlerImpl for EVERY login

```
handlePostLogin()
```

There could be a problem if UserContentUpdater were called during Application startup instead of on Post User Login.
This is because it calls a method which creates the user's SNIPPETS/SHARED folder. We could get into a race condition
with the GroupManagerImpl bean which create the Group-wide snippets shared folder and then looks for individual user's
SNIPPETS/SHARED folders to save the group wide folder into as a child. (This is another reason why I chose the
postloginhandler to run UserContentUpdater).

### Current scenarios for SNIPPETS

1. New RSPace instance. On first APP startup, Init method of AbstractContentInitializer will create SNIPPETS and then
   also SNIPPETS/SHARED folder. Subsequently the GroupManagerImpl will create the Group-wide shared folder and save it
   as a child to each group member's SNIPPETS/SHARED/LabGroups folder.

2. Existing RSPACE instance. On App startup, GroupManagerImpl is called by

```
GroupSharedSnippetsFolderAppInitialiser
```

GroupSharedSnippetsFolderAppInitialiser invokes GroupManagerImpl.

```
createSharedCommunalGroupFolders
```

on every group in the RSpace instance. GroupManagerImpl checks whether a Group has a group-wide shared snippets folder
set and if it does not, then it creates one. It then checks for each USER in the Group if that user has a
SNIPPETS/SHARED/LabGroup folder and if it does it saves the group-wide shared snippets folder inside that as a child.

3. Existing RSpace. On user login, Postloginhandler calls UserContentUpdater. This then calls DefaultUserFolderCreator
   to create the SNIPPETS/SHARED/ folder (and subfolders) if they have not already been created. The code then checks to
   see if there is a group-wide shared snippets folder and if there is it saves that as a child of
   SNIPPETS/SHARED/LabGroup.
4. On investigation of bug RSDEV-1025, users who were pre-this update and had never logged in AND were in no group, did not have the snippet folders. When a sysadmin attempted
   to add such a user to a group a null pointer exception was thrown. The fix was to add a call in addUserToGroup to the userContentUpdater.
