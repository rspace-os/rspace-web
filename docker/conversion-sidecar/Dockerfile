# syntax=docker/dockerfile:1.29
FROM maven:3.9-eclipse-temurin-25@sha256:93b8a14ea2f412782e4e842651273b4d903e35cc496284f178fbbe2d67d00976 AS build
WORKDIR /repo/docker/conversion-sidecar
COPY docker/conversion-sidecar/pom.xml .
COPY docker/conversion-sidecar/src src
COPY src/main/java/com/researchspace/documentconversion/validation /repo/src/main/java/com/researchspace/documentconversion/validation
RUN --mount=type=cache,target=/root/.m2 mvn -B package -DskipTests

FROM ubuntu:26.04@sha256:a8417def3fc37c2d8cf513fe69ef871d415a45a27847779fae461c5047710edd
ENV DEBIAN_FRONTEND=noninteractive \
    LANG=C.UTF-8 \
    LC_ALL=C.UTF-8 \
    TZ=UTC \
    SAL_USE_VCLPLUGIN=svp \
    HOME=/work/rspace-conversion \
    LD_LIBRARY_PATH=/usr/lib/libreoffice/program
RUN apt-get update \
    && apt-get install -y --no-install-recommends \
      openjdk-25-jre-headless \
      bubblewrap \
      curl \
      tini \
      iptables \
      util-linux \
      libreoffice-core-nogui \
      libreoffice-writer-nogui \
      libreoffice-calc-nogui \
      libreoffice-impress-nogui \
      libreoffice-common \
      libreoffice-java-common \
      fontconfig \
      fonts-opensymbol \
      fonts-crosextra-carlito \
      fonts-crosextra-caladea \
      fonts-liberation2 \
      fonts-dejavu-core \
      fonts-noto-core \
      fonts-noto-cjk \
      fonts-noto-color-emoji \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 converter \
    && useradd --system --create-home --uid 10001 --gid 10001 converter \
    && install -d -o converter -g converter -m 0700 /work /work/rspace-conversion
COPY --from=build /repo/docker/conversion-sidecar/target/conversion-sidecar-1.0.0-SNAPSHOT.jar /opt/conversion-sidecar.jar
COPY --chmod=755 docker/conversion-sidecar/entrypoint.sh /usr/local/bin/conversion-entrypoint
EXPOSE 8080
ENTRYPOINT ["/usr/local/bin/conversion-entrypoint"]
