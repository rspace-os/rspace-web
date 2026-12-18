# Property Files

- last updated Feb 2022 RA

Properties are loaded at runtime by Spring's Property Placeholder
mechanism, defined in `applicationContext-resources.xml` and injected by
@Value annotations. A single placeholder reads `defaultDeployment.properties`, then
`deployment.properties`, then `rs.properties`; a property in a later file overrides the same
property in an earlier one. Within a property file, a property occurring more than once takes the
last value. System properties (`-Dkey=value`) and environment variables override all files.
`defaultDeployment.properties` is always on the classpath; `deployment.properties` can be on the
classpath or external.

An inline default in `@Value("${key:default}")` is used only when nothing above defines the key. For a
property defined in `defaultDeployment.properties`, write `@Value("${key}")` so the file is the
single place its default is set.

Some properties are used in JSPs - for example, some UI features may
only be accessible for particular deployments. These properties are
loaded up by StartUpListener class and made available in JSPs through
the application scope variable 'RS_DEPLOY_PROPS' which references the
'PropertyHolder' class.

E.g., `<c:if test="${applicationScope['RS_DEPLOY_PROPS']['userSignup']}">`

Alternatively, you can use the RST tag to access a property defined in 'PropertyHolder' class in a JSP:

`<rst:hasDeploymentProperty name="loginDirectoryOption" value="true">`

## How property file location is resolved.
Property files can be loaded from the classpath, or from external files.

### Development
To provide a uniform developer experience, property files  are located on the classpath in various subfolders of 
`src/main/resources/deployments`

`deployments/dev/deployment.properties` is **not** checked in — it holds local credentials. Copy it
from the checked-in template before your first build; Spring fails to start if it is missing:

```bash
cp src/main/resources/deployments/dev/deployment.properties.example \
   src/main/resources/deployments/dev/deployment.properties
```

`./docker/dev/rspace-dev` makes this copy automatically if you have no file yet, and CI overwrites
it from the template on every run, so a change that lives only in your copy never reaches a build.
Keep the `.example` template limited to dev-specific overrides and credential slots: anything with
a sensible production value belongs in `defaultDeployment.properties`.

If you already had a `deployment.properties` from before it was untracked, back it up before
pulling: git deletes the file if you never edited it, and refuses to switch if you did. Restore
your backup over the fresh copy afterwards.

At build time, the placeholder `${propertyFileDirPlaceholder}/deployment.properties` in
`applicationContext-resources.xml` is resolved by Maven
using values defined in pom.xml. Typically, this will resolve ${propertyFileDirPlaceholder} to `classpath:deployments/dev`

### Production (and AWS FeatureBranch builds)
Property files are externalised to enable easy editing and customization on a per-server basis.

The external property file could be in any location, and may differ between servers. (Typically it is 
`/etc/rspace/deployment.properties`, but this just convention). This means the location must be defined at runtime.

In this case, the Maven build flag `-DpropertyFileDirPlaceholder=\$\{propertyFileDir\}` replaces `${propertyFileDirPlaceholder}/deployment.properties`
with the name of a runtime system property `${propertyFileDir}`. On the production server, `${propertyFileDir}` is
defined in Tomcat configuration file. E.g. `-DpropertyFileDir=/etc/rspace`

### JVM system properties (not Spring-managed)

Some properties are read before the Spring context starts and must be passed as JVM arguments (`-D`), not in deployment property files.

* **files.maxUploadSize** — Maximum upload size in bytes, applied to the total multipart request. Default 52428800 (50MB). Spring 6 removed `CommonsMultipartResolver`, so multipart limits are now applied at servlet registration time by `DispatcherServletInitializer`, which reads this system property. Example: `-Dfiles.maxUploadSize=1000485760` for ~1GB.

## Adding a new property

If this is a property that may need to be altered after deployment, or
may be variable between different deployment builds, and might need to
be edited after installation (i.e., post-build)
then add it to defaultDeployment.properties. Otherwise, add it to
another property file. E.g., rs.properties.

If the property also needs a different value locally, add the override to
`deployments/dev/deployment.properties.example` (and to your own untracked copy) so other
developers pick it up.

**Editing your own `deployments/dev/deployment.properties` is never enough.** That file is
git-ignored, so a property you add or change there exists only on your machine: colleagues,
CI and the Docker dev stack all seed a fresh copy from
`deployment.properties.example` and will never see it. The pre-commit hook blocks the file
outright, so put the change in the template (and in `defaultDeployment.properties` when it has a
sensible production value), then copy it down into your own file.

For each deployment/subfolder, override if need be, if it is clear what
value should be used by different deployments.

If the value must be set, then add in a commented out value to each
deployment property file indicating that this property must be set.

### Documenting the new property
Add the property and an explanation of its purpose to RSpaceConfiguration.md.
Also add it to the ChangeLog (e.g.`DevDocs/public/Changelog-v1-to-v2.md`) so that people
installing are aware of the new property.

### Usage in JSPs
If the property is to be used in a JSP, then inject the property into
PropertyHolder class and provide a getter method for the property.
PropertyHolder is a normal Spring bean that can be used in
Controllers/StartupListener.
