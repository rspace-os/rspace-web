#!/usr/bin/env bash
# Entrypoint for the RSpace backend dev container.
#
# Launches `mvn jetty:run` against the bind-mounted worktree at /rspace.
#
# Jetty's Maven plugin is configured (in pom.xml) with <scan>0</scan>, which
# means "redeploy the webapp when a line is read on stdin". We keep a FIFO open
# as Jetty's stdin so that:
#   * Jetty never sees EOF (which would otherwise spin or disable redeploys), and
#   * `rspace-dev reload` can trigger a fast webapp redeploy by writing a line
#     to the FIFO, without a full JVM/container restart.
set -euo pipefail

RS_FILE_BASE="${RS_FILE_BASE:-/var/rspace/filestore}"
DB_MODE="${RSPACE_DB_MODE:-keepdbintact}"
JDBC_URL="${JDBC_URL:-jdbc:mysql://db:3306/rspace}"
JDBC_URL_MAVEN="${JDBC_URL_MAVEN:-jdbc:mysql://db:3306}"
VITE_ORIGIN="${VITE_ORIGIN:-http://localhost:5173}"
APP_PUBLIC_PORT="${APP_PUBLIC_PORT:-8080}"
# Add the ?v= cache-busting token to legacy /scripts & /styles asset URLs even in
# dev mode (default on). Set RSPACE_LEGACY_ASSET_CACHE_BUSTING=false when
# debugging legacy frontend assets so the browser always refetches.
LEGACY_ASSET_CACHE_BUSTING="${RSPACE_LEGACY_ASSET_CACHE_BUSTING:-true}"
# Rebuild the Lucene full-text index on startup (default off — it slows boot and
# is rarely needed in dev). Set RSPACE_INDEX_ON_STARTUP=true to force a reindex.
INDEX_ON_STARTUP="${RSPACE_INDEX_ON_STARTUP:-false}"
# Browsers scope cookies by host only, so concurrent worktree instances on
# different localhost ports would overwrite each other's JSESSIONID and log
# each other out. Each instance therefore gets a session cookie named after
# its (worktree-unique) host port.
SESSION_COOKIE_NAME="${RSPACE_SESSION_COOKIE_NAME:-JSESSIONID_${APP_PUBLIC_PORT}}"
# Volume-backed search index dirs (outside the bind mount). Under jetty:run the
# default index base is unset, so without these Lucene scatters per-entity index
# directories into the worktree root.
SEARCH_INDEX_DIR="${SEARCH_INDEX_DIR:-/var/rspace/search/hibernate}"
LUCENE_INDEX_DIR="${LUCENE_INDEX_DIR:-/var/rspace/search/lucene}"
FIFO=/tmp/jetty.in

# RSpace fails to start if these directories do not exist.
mkdir -p "${RS_FILE_BASE}" "${SEARCH_INDEX_DIR}" "${LUCENE_INDEX_DIR}"

# Put the HotswapAgent config on the webapp classpath (target/classes), so the
# agent reads it for the application's class loader. Copied on every start so it
# survives a fresh target volume.
if [ "${RSPACE_HOTSWAP:-true}" != "false" ] && [ -f /rspace/docker/dev/hotswap-agent.properties ]; then
  mkdir -p /rspace/target/classes
  cp /rspace/docker/dev/hotswap-agent.properties /rspace/target/classes/hotswap-agent.properties
fi

# Set up the redeploy FIFO and hold it open for writing so the reader (Jetty)
# never receives EOF. The background writer blocks until the `exec` below opens
# the read end, at which point both rendezvous and the script continues.
rm -f "${FIFO}"
mkfifo "${FIFO}"
# (A plain loop rather than `sleep infinity`, which is GNU-coreutils-only and
# would break if MAVEN_IMAGE is overridden to a BusyBox/Alpine-based image.)
( exec > "${FIFO}"; while :; do sleep 3600; done ) &

# Remote JVM debugging (JDWP) for IDEs such as IntelliJ's "Remote JVM Debug".
# jetty:run runs in this Maven JVM, so putting the agent on MAVEN_OPTS debugs the
# app. Enabled by default; set RSPACE_DEBUG=false to disable. suspend=n so the
# app starts without waiting for a debugger (set RSPACE_DEBUG_SUSPEND=y to pause
# startup until the IDE attaches). It listens on 5005 in the container, published
# on the host as this worktree's debug port.
if [ "${RSPACE_DEBUG:-true}" != "false" ]; then
  export MAVEN_OPTS="${MAVEN_OPTS:-} -agentlib:jdwp=transport=dt_socket,server=y,suspend=${RSPACE_DEBUG_SUSPEND:-n},address=*:5005"
  echo "[entrypoint] JDWP debug listening on container port 5005 (suspend=${RSPACE_DEBUG_SUSPEND:-n})"
fi

# Enhanced class redefinition via JetBrains Runtime (DCEVM) + HotswapAgent. The
# app runs in this Maven JVM (JBR), so the flags go on MAVEN_OPTS. This lets the
# IDE's hot code replace redefine changed classes (incl. structural changes) in
# the running JVM over JDWP. See hotswap-agent.properties for which plugins are
# disabled, and README "Hot reloading Java". Set RSPACE_HOTSWAP=false to disable.
if [ "${RSPACE_HOTSWAP:-true}" != "false" ]; then
  export MAVEN_OPTS="${MAVEN_OPTS:-} -XX:+AllowEnhancedClassRedefinition -XX:HotswapAgent=external -javaagent:/opt/hotswap/hotswap-agent.jar"
  echo "[entrypoint] HotswapAgent enabled (JBR enhanced class redefinition)"
fi

# Optional chemistry microservice (rspace-dev up --chemistry). Points the app's
# chemistry features at the in-network service; with the flag off the chemistry.*
# properties stay at their (empty/disabled) defaults.
CHEMISTRY_ARGS=()
if [ "${RSPACE_CHEMISTRY:-false}" = "true" ]; then
  CHEMISTRY_ARGS=(
    -Dchemistry.provider=indigo
    "-Dchemistry.service.url=${CHEMISTRY_SERVICE_URL:-http://chemistry:8090}"
  )
  echo "[entrypoint] Chemistry service enabled at ${CHEMISTRY_SERVICE_URL:-http://chemistry:8090}"
fi

# Optional third-party integration mocks (rspace-dev up --e2e). The mock
# server runs beside Vite in the network namespace shared by both containers,
# so localhost is intentionally correct here.
# Keep this list in sync with the mock block in .github/workflows/e2e.yml.
E2E_MOCK_ARGS=()
if [ "${RSPACE_E2E_MOCKS:-false}" = "true" ]; then
  E2E_MOCK_URL="http://localhost:${E2E_MOCK_PORT:-9099}"
  E2E_MOCK_ARGS=(
    "-Dpubchem.base.url=${E2E_MOCK_URL}"
    "-Dfieldmark.api.url=${E2E_MOCK_URL}"
    "-Dsnapgene.web.url=${E2E_MOCK_URL}"
    "-Dzenodo.url=${E2E_MOCK_URL}"
    "-Dgalaxy.server.config=[{\"alias\":\"mock\",\"url\":\"${E2E_MOCK_URL}\"}]"
    "-Dpyrat.server.config={\"mock\":{\"url\":\"${E2E_MOCK_URL}\",\"token\":\"mock-server-token\"}}"
    "-Domero.api.url=${E2E_MOCK_URL}"
    "-Ddmptool.base.url=${E2E_MOCK_URL}"
    "-Ddmpassistant.base.url=${E2E_MOCK_URL}/dmpassistant"
    "-Ddmponline.base.url=${E2E_MOCK_URL}/dmponline"
    "-Draid.server.config={\"mock\":{\"url\":\"${E2E_MOCK_URL}/raid-api\",\"authUrl\":\"${E2E_MOCK_URL}/raid-auth\",\"servicePointId\":1,\"clientId\":\"mock-client\",\"clientSecret\":\"mock-secret\"}}"
    "-Ddryad.base.url=${E2E_MOCK_URL}/dryad"
    "-Ddryad.client.id=mock-client"
    "-Ddryad.client.secret=mock-secret"
    "-Dclustermarket.api.url=${E2E_MOCK_URL}/calira-api/"
    "-Dclustermarket.web.url=${E2E_MOCK_URL}/calira-web/"
    "-Dclustermarket.client.id=mock-client"
    "-Dclustermarket.secret=mock-secret"
    "-Dargos.url=${E2E_MOCK_URL}/argos-api"
    "-Ddcd.base.url=${E2E_MOCK_URL}/dcd"
    "-Ddcd.client.id=mock-client"
    "-Ddcd.client.secret=mock-secret"
    "-Downcloud.url=${E2E_MOCK_URL}/owncloud"
    "-Downcloud.client.id=mock-client"
    "-Downcloud.secret=mock-secret"
    "-Dnextcloud.url=${E2E_MOCK_URL}/nextcloud"
    "-Dnextcloud.client.id=mock-client"
    "-Dnextcloud.secret=mock-secret"
    "-Dnextcloud.server.name=Nextcloud"
    "-Dprotocolsio.client.id=mock-client"
    "-Dprotocolsio.secret=mock-secret"
    "-Dprotocolsio.oauth.authorize.url=${E2E_MOCK_URL}/protocolsio/oauth/authorize"
    "-Dprotocolsio.oauth.token.url=${E2E_MOCK_URL}/protocolsio/oauth/token"
    "-Dgithub.client.id=mock-client"
    "-Dgithub.secret=mock-secret"
    "-Dgithub.oauth.authorize.url=${E2E_MOCK_URL}/github/oauth/authorize"
    "-Dgithub.oauth.access.token.url=${E2E_MOCK_URL}/github/oauth/token"
    "-Dgithub.api.base.url=${E2E_MOCK_URL}/github-api"
    "-Dorcid.oauth.authorize.url=${E2E_MOCK_URL}/orcid/oauth/authorize"
    "-Dorcid.oauth.token.url=${E2E_MOCK_URL}/orcid/oauth/token"
    "-Dslack.client.id=mock-client"
    "-Dslack.secret=mock-secret"
    "-Dslack.signing.secret=mock-signing-secret"
    "-Dslack.oauth.authorize.url=${E2E_MOCK_URL}/slack/oauth/authorize"
    "-Dslack.api.base.url=${E2E_MOCK_URL}/slack-api"
    "-Dslack.webhook.allowed.origins=${E2E_MOCK_URL}"
    "-Dmsteams.webhook.allowed.origins=${E2E_MOCK_URL}"
    "-Dror.api.url=${E2E_MOCK_URL}/ror"
    "-Dpidinst.lookup.datacite.url=${E2E_MOCK_URL}"
    "-Dpidinst.lookup.b2inst.url=${E2E_MOCK_URL}"
    "-Dnetfilestores.s3.global.credentials.accessKey=rspacetest"
    "-Dnetfilestores.s3.global.credentials.secretKey=rspacetestsecret"
    # The local iRODS HTTP API container has no TLS.
    "-Dnetfilestores.irods.httpApi.allowHttp=true"
  )
  echo "[entrypoint] E2E integration mocks enabled at ${E2E_MOCK_URL}"
fi

# Optional Mailpit SMTP catcher (rspace-dev up --mailpit).
MAILPIT_ARGS=()
if [ "${RSPACE_MAILPIT:-false}" = "true" ]; then
  MAILPIT_ARGS=(
    -Demail.enabled=true
    -Dmail.emailHost=mailpit
    -Dmail.port=1025
    -Dmail.emailAccount=mailpit
    -Dmail.password=mailpit
    -Dmail.ssl.enabled=false
    -Dmail.from=noreply@rspace-e2e.local
  )
  echo "[entrypoint] Mailpit enabled — SMTP at mailpit:1025, UI/API on the published host port"
fi

# OpenTelemetry settings for the observability profile.
OTEL_JETTY_ARGS=()
if [ "${RSPACE_OTEL:-false}" = "true" ]; then
  export MAVEN_OPTS="${MAVEN_OPTS:-} -javaagent:/opt/otel/opentelemetry-javaagent.jar"
  export OTEL_SERVICE_NAME="${OTEL_SERVICE_NAME:-rspace-backend}"
  export OTEL_RESOURCE_ATTRIBUTES="${OTEL_RESOURCE_ATTRIBUTES:-deployment.environment=dev,service.namespace=rspace}"
  export OTEL_EXPORTER_OTLP_ENDPOINT="${OTEL_EXPORTER_OTLP_ENDPOINT:-http://otel-collector:4317}"
  export OTEL_EXPORTER_OTLP_PROTOCOL="${OTEL_EXPORTER_OTLP_PROTOCOL:-grpc}"
  export OTEL_TRACES_EXPORTER="${OTEL_TRACES_EXPORTER:-otlp}"
  export OTEL_METRICS_EXPORTER="${OTEL_METRICS_EXPORTER:-otlp}"
  export OTEL_LOGS_EXPORTER="${OTEL_LOGS_EXPORTER:-otlp}"
  export OTEL_EXPORTER_OTLP_METRICS_TEMPORALITY_PREFERENCE="${OTEL_EXPORTER_OTLP_METRICS_TEMPORALITY_PREFERENCE:-delta}"
  export OTEL_INSTRUMENTATION_HIBERNATE_ENABLED="${OTEL_INSTRUMENTATION_HIBERNATE_ENABLED:-false}"
  OTEL_EXTENSION_JARS=""
  for ext_jar in /opt/otel/opentelemetry-span-stacktrace.jar /opt/otel/opentelemetry-inferred-spans.jar; do
    [ -f "${ext_jar}" ] && OTEL_EXTENSION_JARS="${OTEL_EXTENSION_JARS:+${OTEL_EXTENSION_JARS},}${ext_jar}"
  done
  if [ -n "${OTEL_EXTENSION_JARS}" ]; then
    export OTEL_JAVAAGENT_EXTENSIONS="${OTEL_JAVAAGENT_EXTENSIONS:-${OTEL_EXTENSION_JARS}}"
  fi
  if [ -f /opt/otel/opentelemetry-span-stacktrace.jar ]; then
    export OTEL_JAVA_EXPERIMENTAL_SPAN_STACKTRACE_MIN_DURATION="${OTEL_JAVA_EXPERIMENTAL_SPAN_STACKTRACE_MIN_DURATION:-5ms}"
  fi
  if [ -f /opt/otel/opentelemetry-inferred-spans.jar ]; then
    export OTEL_INFERRED_SPANS_ENABLED="${OTEL_INFERRED_SPANS_ENABLED:-true}"
  fi
  OTEL_JETTY_ARGS+=(
    "-Drs.otel.web.enabled=true"
  )
  echo "[entrypoint] OpenTelemetry agent enabled -> ${OTEL_EXPORTER_OTLP_ENDPOINT}"
fi

echo "[entrypoint] Starting RSpace (db mode: ${DB_MODE}) ..."
echo "[entrypoint] App will be reachable on the host at http://localhost:${APP_PUBLIC_PORT}"

# jetty:run executes the Maven lifecycle up to test-compile in this same JVM, so
# the -D system properties below reach Spring at runtime and the Maven build
# plugins (e.g. the drop-recreate-db SQL step) at build time.
exec mvn -B jetty:run \
  "${CHEMISTRY_ARGS[@]}" \
  "${E2E_MOCK_ARGS[@]}" \
  "${MAILPIT_ARGS[@]}" \
  -Denvironment="${DB_MODE}" \
  -Dspring.profiles.active=prod \
  -DreactDevMode=true \
  -DviteDevServerOrigin="${VITE_ORIGIN}" \
  -Djdbc.url="${JDBC_URL}" \
  -Djdbc.url.maven="${JDBC_URL_MAVEN}" \
  -DRS_FILE_BASE="${RS_FILE_BASE}" \
  -Drs.hibernate.searchIndex.folder="${SEARCH_INDEX_DIR}" \
  -Drs.attachment.lucene.index.dir="${LUCENE_INDEX_DIR}" \
  -DlegacyAssetCacheBustingInDevMode="${LEGACY_ASSET_CACHE_BUSTING}" \
  -Drs.indexOnstartup="${INDEX_ON_STARTUP}" \
  -Dserver.urls.prefix="http://localhost:${APP_PUBLIC_PORT}" \
  -Drs.session.cookie.name="${SESSION_COOKIE_NAME}" \
  -DRS.devlogLevel=INFO \
  -Dlog4j2.configurationFile=log4j2-dev.xml \
  ${OTEL_JETTY_ARGS[@]+"${OTEL_JETTY_ARGS[@]}"} \
  < "${FIFO}"
