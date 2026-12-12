#!/usr/bin/env bash

set -euo pipefail

: "${CHEMISTRY_URL:?CHEMISTRY_URL must point to the OSS chemistry service}"
: "${JDBC_DB:?JDBC_DB must name the test database}"
: "${JDBC_URL:?JDBC_URL must point to the test database server}"
: "${RS_FILE_BASE:?RS_FILE_BASE must point to the test filestore}"

chemistry_ready=false
for _ in $(seq 1 30); do
  if curl --fail --silent --output /dev/null --connect-timeout 2 --max-time 5 \
    --header 'Content-Type: application/json' \
    --data '{"input":"C","inputFormat":"smiles","outputFormat":"mol"}' \
    "${CHEMISTRY_URL%/}/chemistry/convert"; then
    chemistry_ready=true
    break
  fi
  sleep 2
done

if [[ "${chemistry_ready}" != "true" ]]; then
  echo "Chemistry service did not become ready at ${CHEMISTRY_URL}" >&2
  exit 1
fi

# integrationTests runs the integration test tasks only (no unit tests), as Maven's
# integration-test -DskipUnitTests=true did; --continue lets every task report.
# Unset: compile and test on the JDK running Gradle. MAVEN_TOOLCHAIN_JAVA_VERSION wins when set,
# as in the Jenkinsfile.
java_version="${MAVEN_TOOLCHAIN_JAVA_VERSION:-${TOOLCHAIN_JAVA_VERSION:-}}"
./gradlew --continue clean integrationTests -Denvironment=drop-recreate-db \
  -DincludedTestGroups=chemistry -DexcludedTestGroups= \
  -Dchemistry.provider=indigo -Dchemistry.service.url="${CHEMISTRY_URL}" \
  ${java_version:+-Djava-version="${java_version}"} \
  -Djavax.xml.accessExternalDTD=all \
  -Dlog4j2.configurationFile=log4j2-dev.xml \
  -Djdbc.server.db="${JDBC_DB}" -Djdbc.url="${JDBC_URL}" \
  -DRS.devlogLevel=INFO \
  -DRS_FILE_BASE="${RS_FILE_BASE}"
