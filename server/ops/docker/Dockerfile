# syntax=docker/dockerfile:1.29

## Node.js for the target platform (provides the binary used to assemble SEA executables)
FROM node:24.22-bookworm-slim AS kroki-node-target

## Nomnoml
FROM --platform=$BUILDPLATFORM node:24.22-bookworm-slim AS kroki-builder-nomnoml

COPY --from=nomnoml index.js package.json package-lock.json biome.json sea-config.json /app/
WORKDIR /app

RUN npm install --no-audit --no-fund --no-update-notifier --loglevel=error && npm run lint
RUN npm run build:bundle && npm run build:blob
COPY --from=kroki-node-target /usr/local/bin/node /app/build/app.bin
RUN npm run build:inject

## Vega
FROM --platform=$BUILDPLATFORM ubuntu:resolute AS kroki-builder-vega

RUN apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -qq --no-install-recommends --yes \
    curl \
    ca-certificates \
    unzip > /dev/null && \
    apt-get clean && apt-get autoremove -qq > /dev/null

RUN curl -fsSL https://deno.land/install.sh | DENO_INSTALL=/usr/local sh

COPY --from=vega src /app/src
COPY --from=vega tests /app/tests
COPY --from=vega deno.json deno.lock /app/

WORKDIR /app

# --allow-ffi is required to load the native addon of canvas, the binary revokes it before it parses a specification (see vega/src/sandbox.js).
# --no-prompt makes sure that a revoked (or missing) permission cannot be granted again.
ARG TARGETARCH
RUN case "${TARGETARCH}" in \
    "amd64") ARCH="x86_64" ;; \
    "arm64") ARCH="aarch64" ;; \
    *) echo "Unsupported arch: ${TARGETARCH}" && exit 1 ;; \
    esac && \
    deno compile --quiet --target="${ARCH}-unknown-linux-gnu" --include=node_modules --node-modules-dir=auto --allow-ffi --no-prompt --output "app.bin" ./src/main.ts && \
    ls -lh app.bin

## DBML
FROM --platform=$BUILDPLATFORM node:24.22-bookworm-slim AS kroki-builder-dbml

COPY --from=dbml index.js package.json package-lock.json biome.json sea-config.json /app/
WORKDIR /app

RUN npm install --no-audit --no-fund --no-update-notifier --loglevel=error && npm run lint
RUN npm run build:bundle && npm run build:blob
COPY --from=kroki-node-target /usr/local/bin/node /app/build/app.bin
RUN npm run build:inject

## Wavedrom
FROM --platform=$BUILDPLATFORM node:24.22-bookworm-slim AS kroki-builder-wavedrom

COPY --from=wavedrom index.js convert.js package.json package-lock.json biome.json sea-config.json /app/
WORKDIR /app

RUN npm install --no-audit --no-fund --no-update-notifier --loglevel=error && npm run lint
RUN npm run build:bundle && npm run build:blob
COPY --from=kroki-node-target /usr/local/bin/node /app/build/app.bin
RUN npm run build:inject

## Bytefield
FROM --platform=$BUILDPLATFORM node:24.22-bookworm-slim AS kroki-builder-bytefield

COPY --from=bytefield index.js package.json package-lock.json biome.json sea-config.json /app/
WORKDIR /app

RUN npm install --no-audit --no-fund --no-update-notifier --loglevel=error && npm run lint
RUN npm run build:bundle && npm run build:blob
COPY --from=kroki-node-target /usr/local/bin/node /app/build/app.bin
RUN npm run build:inject

## Symbolator (built by the "Tool images" workflow, see tools/symbolator)
# renovate: datasource=github-tags depName=zebreus/symbolator extractVersion=^v(?<version>.+)$
FROM ghcr.io/yuzutech/kroki-builder-symbolator:1.2.2 AS kroki-builder-static-symbolator

## Pikchr (built by the "Tool images" workflow, see tools/pikchr)
FROM ghcr.io/yuzutech/kroki-builder-pikchr:85e65b968651b342c46e6334f4772b45d6cbb4317c5cbaa95d207779a50c6709 AS kroki-builder-static-pikchr

## SVGBob
FROM --platform=$BUILDPLATFORM rust:1.98-slim-bullseye AS kroki-builder-static-svgbob

# Install cross-compilation tools
RUN apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -qq --no-install-recommends --yes \
    gcc-aarch64-linux-gnu \
    gcc-x86-64-linux-gnu \
    libc6-dev-amd64-cross \
    libc6-dev-arm64-cross > /dev/null && \
    apt-get clean && apt-get autoremove -qq > /dev/null

COPY ops/docker/Cargo.toml .
COPY ops/docker/.cargo .cargo

ARG TARGETARCH
ENV CARGO_REGISTRIES_CRATES_IO_PROTOCOL=sparse
RUN SVGBOB_VERSION=`cat Cargo.toml | grep "svgbob_cli =" | sed -r 's/.*"([^"]+)"/\1/'` && \
    case $TARGETARCH in \
        "amd64") RUST_TARGET_ARCH=x86_64 ;; \
        "arm64") RUST_TARGET_ARCH=aarch64 ;; \
        *) RUST_TARGET_ARCH=$TARGETARCH ;; \
    esac && \
    rustup target add $RUST_TARGET_ARCH-unknown-linux-gnu && \
    cargo install --quiet --target $RUST_TARGET_ARCH-unknown-linux-gnu --version $SVGBOB_VERSION svgbob_cli

## Lini
FROM --platform=$BUILDPLATFORM rust:1.98-slim-bullseye AS kroki-builder-static-lini

# Install cross-compilation tools
RUN apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -qq --no-install-recommends --yes \
    gcc-aarch64-linux-gnu \
    gcc-x86-64-linux-gnu \
    libc6-dev-amd64-cross \
    libc6-dev-arm64-cross > /dev/null && \
    apt-get clean && apt-get autoremove -qq > /dev/null

COPY ops/docker/Cargo.toml .
COPY ops/docker/.cargo .cargo

ARG TARGETARCH
ENV CARGO_REGISTRIES_CRATES_IO_PROTOCOL=sparse
RUN LINI_VERSION=`cat Cargo.toml | grep "^lini =" | sed -r 's/.*"([^"]+)"/\1/'` && \
    case $TARGETARCH in \
        "amd64") RUST_TARGET_ARCH=x86_64 ;; \
        "arm64") RUST_TARGET_ARCH=aarch64 ;; \
        *) RUST_TARGET_ARCH=$TARGETARCH ;; \
    esac && \
    rustup target add $RUST_TARGET_ARCH-unknown-linux-gnu && \
    cargo install --quiet --locked --target $RUST_TARGET_ARCH-unknown-linux-gnu --version $LINI_VERSION lini

## Erd (built by the "Tool images" workflow, see tools/erd)
# renovate: datasource=github-tags depName=BurntSushi/erd extractVersion=^v(?<version>.+)$
FROM ghcr.io/yuzutech/kroki-builder-erd:0.2.2 AS erd

## Graphviz (built by the "Tool images" workflow, see tools/graphviz)
# renovate: datasource=gitlab-releases depName=graphviz/graphviz registryUrl=https://gitlab.com
FROM ghcr.io/yuzutech/kroki-builder-graphviz:16.1.3 AS graphviz

## blockdiag (built by the "Tool images" workflow, see tools/blockdiag)
# renovate: datasource=github-tags depName=yuzutech/blockdiag extractVersion=^v(?<version>.+)$
FROM ghcr.io/yuzutech/kroki-builder-blockdiag:3.4.3 AS blockdiag

## WireViz (built by the "Tool images" workflow, see tools/wireviz)
# renovate: datasource=github-tags depName=yuzutech/WireViz extractVersion=^v(?<version>.+)$
FROM ghcr.io/yuzutech/kroki-builder-wireviz:0.3.3 AS wireviz

## ditaa (built by the "Tool images" workflow, see tools/ditaa)
# renovate: datasource=github-tags depName=pepijnve/ditaa extractVersion=^mini-(?<version>.+)$
FROM ghcr.io/yuzutech/kroki-builder-ditaa:1.0.3 AS ditaa

## UMLet (built by the "Tool images" workflow, see tools/umlet)
# renovate: datasource=github-tags depName=umlet/umlet extractVersion=^v(?<version>\d+\.\d+(\.\d+)?)$
FROM ghcr.io/yuzutech/kroki-builder-umlet:15.1 AS umlet

## GoAT
FROM --platform=$BUILDPLATFORM golang:1.27.4-alpine AS kroki-builder-goat

ARG GOAT_VERSION=0.5.1

RUN apk add --quiet --no-cache git
ARG TARGETOS
ARG TARGETARCH
# Cross-compile for the target platform: when it differs from the build platform,
# go install puts the binary in /go/bin/<os>_<arch>/ instead of /go/bin/
RUN CGO_ENABLED=0 GOOS=${TARGETOS} GOARCH=${TARGETARCH} go install "github.com/blampe/goat/cmd/goat@v${GOAT_VERSION}" && \
    if [ -f "/go/bin/${TARGETOS}_${TARGETARCH}/goat" ]; then mv "/go/bin/${TARGETOS}_${TARGETARCH}/goat" /go/bin/goat; fi

## D2
FROM --platform=$BUILDPLATFORM golang:1.27.4-alpine AS kroki-builder-d2

ARG D2_VERSION="0.11.0"

RUN apk add --quiet --no-cache git
RUN git clone --quiet --depth 1 --branch "v${D2_VERSION}" https://github.com/d2lang/d2.git /src
WORKDIR /src
ARG TARGETOS
ARG TARGETARCH
RUN CGO_ENABLED=0 GOOS=${TARGETOS} GOARCH=${TARGETARCH} go build -mod=readonly -trimpath \
    -ldflags "-s -w -X github.com/d2lang/d2/lib/version.Version=v${D2_VERSION}" -o /go/bin/d2 .

## yuzutech/kroki
FROM eclipse-temurin:21.0.13.1_2-jre-resolute AS jre-amd64
# The arm64 image of 21.0.13.1 is not published yet on Docker Hub (the docker-library arm64 build lags behind).
# CVE-2026-114938 only affects the x86 AVX-512 Base64 decoder, so arm64 can stay on 21.0.13 in the meantime.
# TODO: use a single eclipse-temurin:21.0.13.1_2-jre-resolute base again once the arm64 image is available
FROM eclipse-temurin:21.0.13_9-jre-resolute AS jre-arm64

FROM jre-${TARGETARCH}

ARG DVISVGM_VERSION="3.6+ds-1"
ARG PLANTUML_VERSION="1.2026.10"
ARG TARGETARCH

RUN apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -qq --no-install-recommends --yes \
    adduser > /dev/null && \
    addgroup --gecos 1001 kroki && adduser --disabled-password --ingroup kroki -u 1001 kroki

# For TikZ
#
# * ghostscript - Dynamically linked dependency required by dvisvgm
# * poppler-utils - Provides pdftocairo for latex to jpeg and png
# * texlive - Provides latex
# * texlive-latexextra - Provides the "standalone" package to remove figure
#   captions
# * texlive-pictures - Provides various graphics packages like "circuitikz"
# * texlive-science - Provides various science packages like "siunitx"
RUN apt-get update -qq && DEBIAN_FRONTEND=noninteractive apt-get install -qq --no-install-recommends --yes \
    unzip \
    dvisvgm=$DVISVGM_VERSION \
    libpango1.0-dev \
    librsvg2-dev \
    fonts-freefont-ttf \
    fonts-liberation \
    fonts-noto-cjk \
    ghostscript \
    giflib-tools \
    gsfonts \
    libnuma1 \
    libgd3 \
    libgif-dev \
    libjpeg-dev \
    libgirepository-1.0-1 \
    libcairo2-dev \
    libcairo-gobject2 \
    libjpeg9 \
    libpango-1.0-0 \
    libpangocairo-1.0-0 \
    poppler-utils \
    texlive \
    texlive-latex-extra \
    texlive-pictures \
    texlive-pstricks \
    texlive-science > /dev/null && \
    apt-get clean && apt-get autoremove -qq > /dev/null

COPY --from=vega packages packages
RUN dpkg -i packages/libjpeg62-turbo_2.1.5-4_${TARGETARCH}.deb

RUN curl -fsSL "https://github.com/plantuml/plantuml/releases/download/v${PLANTUML_VERSION}/native-plantuml-linux-${TARGETARCH}-${PLANTUML_VERSION}.zip" -o plantuml-bin.zip && \
    unzip -q plantuml-bin.zip -d plantuml && \
    mv plantuml/* /usr/bin/ && \
    chmod +x /usr/bin/plantuml

COPY --from=blockdiag /usr/bin/blockdiag /usr/bin/blockdiag
# ditaa and UMLet native binaries load the AWT shared libraries located next to them
COPY --from=ditaa /opt/ditaa /opt/ditaa
COPY --from=umlet /opt/umlet /opt/umlet
RUN ln -s /opt/ditaa/ditaa /usr/bin/ditaa && \
    ln -s /opt/umlet/umlet /usr/bin/umlet
COPY --from=wireviz /usr/bin/wireviz /usr/bin/wireviz
COPY --from=erd /usr/bin/erd /usr/bin/erd
COPY --from=graphviz /usr/bin/dot /usr/bin/dot
COPY --from=kroki-builder-bytefield /app/build/app.bin /usr/bin/bytefield
COPY --from=kroki-builder-dbml /app/build/app.bin /usr/bin/dbml
COPY --from=kroki-builder-nomnoml /app/build/app.bin /usr/bin/nomnoml
COPY --from=kroki-builder-static-pikchr /usr/bin/pikchr /usr/bin/pikchr
COPY --from=kroki-builder-static-svgbob /usr/local/cargo/bin/svgbob_cli /usr/bin/svgbob
COPY --from=kroki-builder-static-symbolator /usr/bin/symbolator /usr/bin/symbolator
COPY --from=kroki-builder-vega /app/app.bin /usr/bin/vega
COPY --from=kroki-builder-wavedrom /app/build/app.bin /usr/bin/wavedrom
COPY --from=tikz tikz2svg dvi-strip-ps-specials /usr/bin/
COPY --from=kroki-builder-goat /go/bin/goat /usr/bin/goat
COPY --from=kroki-builder-d2 /go/bin/d2 /usr/bin/d2
COPY --from=kroki-builder-static-lini /usr/local/cargo/bin/lini /usr/bin/lini

# The server and its configuration are owned by root (no --chown), so the kroki user, the user the server runs as,
# can read them but not replace them: code that a diagram manages to run in the container must not survive a restart.
COPY ops/docker/logback.xml /etc/kroki/logback.xml

ENV KROKI_CONTAINER_SUPPORT=""
ENV KROKI_SAFE_MODE=secure
ENV KROKI_SVGBOB_BIN_PATH=/usr/bin/svgbob
ENV KROKI_ERD_BIN_PATH=/usr/bin/erd
ENV KROKI_DOT_BIN_PATH=/usr/bin/dot
ENV KROKI_NOMNOML_BIN_PATH=/usr/bin/nomnoml
ENV KROKI_VEGA_BIN_PATH=/usr/bin/vega
ENV KROKI_DBML_BIN_PATH=/usr/bin/dbml
ENV KROKI_WAVEDROM_BIN_PATH=/usr/bin/wavedrom
ENV KROKI_BYTEFIELD_BIN_PATH=/usr/bin/bytefield
ENV KROKI_PIKCHR_BIN_PATH=/usr/bin/pikchr
ENV KROKI_D2_BIN_PATH=/usr/bin/d2
ENV KROKI_UMLET_BIN_PATH=/usr/bin/umlet
ENV KROKI_PLANTUML_BIN_PATH=/usr/bin/plantuml
ENV KROKI_TIKZ2SVG_BIN_PATH=/usr/bin/tikz2svg
ENV KROKI_DITAA_BIN_PATH=/usr/bin/ditaa
ENV KROKI_SYMBOLATOR_BIN_PATH=/usr/bin/symbolator
ENV KROKI_WIREVIZ_BIN_PATH=/usr/bin/wireviz
ENV KROKI_LINI_BIN_PATH=/usr/bin/lini
# Additional JVM options. They come after the default options set in the ENTRYPOINT, and the JVM keeps the last value
# of an option, so they can also override a default (for instance, -XX:-DisableAttachMechanism).
ENV JAVA_OPTS=""

COPY target/kroki-server.jar /usr/local/kroki/kroki-server.jar

RUN mkdir /tmp/vertx-cache && chown kroki:kroki /tmp/vertx-cache

EXPOSE 8000

USER kroki

# The Attach mechanism lets a local process of the same user load a Java agent, that is to say run code, in the JVM.
# It is disabled so that code that a diagram manages to run in the container cannot use it to take over the server.
# A Java agent given at startup (-javaagent) is not affected.
ENTRYPOINT exec java \
  -XX:+DisableAttachMechanism \
  -Dlogback.configurationFile=/etc/kroki/logback.xml \
  -Dvertx.logger-delegate-factory-class-name=io.vertx.core.logging.SLF4JLogDelegateFactory \
  $JAVA_OPTS \
  -jar /usr/local/kroki/kroki-server.jar
