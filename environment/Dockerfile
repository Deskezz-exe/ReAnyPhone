# The Linux system that the app unpacks on the phone, in parts. Built for linux/arm64 only; see build.sh.
#   base      Debian with Node.js, Bun, pnpm, Python, ffmpeg and common tools; always installed
#   opencode  the OpenCode agent, in /opt/opencode
#   deepseek  the DeepSeek Harness agent, in /opt/deepseek
#   whisper   speech recognition: whisper.cpp in /opt/whisper, GigaAM through sherpa-onnx in /opt/speech
ARG DEBIAN_IMAGE

FROM ${DEBIAN_IMAGE} AS base
ARG NODE_VERSION
ARG NODE_SHA256
ARG BUN_VERSION
ARG BUN_SHA256
ARG PNPM_VERSION
SHELL ["/bin/bash", "-euo", "pipefail", "-c"]
ENV DEBIAN_FRONTEND=noninteractive

RUN apt-get update \
 && apt-get install -y --no-install-recommends \
      ca-certificates curl wget git openssh-client procps less nano file jq ripgrep sqlite3 \
      xz-utils zip unzip bzip2 \
      build-essential pkg-config \
      python3 python3-pip python3-venv \
      ffmpeg imagemagick \
      fontconfig fonts-liberation fonts-noto-core fonts-noto-mono fonts-noto-color-emoji \
 && apt-get clean \
 && rm -rf /var/lib/apt/lists/* /var/log/apt /var/log/dpkg.log

RUN curl -fsSL --retry 5 -o /tmp/node.tar.xz \
      "https://nodejs.org/dist/v${NODE_VERSION}/node-v${NODE_VERSION}-linux-arm64.tar.xz" \
 && echo "${NODE_SHA256}  /tmp/node.tar.xz" | sha256sum --check \
 && tar -xJf /tmp/node.tar.xz -C /usr/local --strip-components=1 --no-same-owner \
      --exclude='*/include' --exclude='*/share' --exclude='*.md' \
 && rm /tmp/node.tar.xz

RUN curl -fsSL --retry 5 -o /tmp/bun.zip \
      "https://github.com/oven-sh/bun/releases/download/bun-v${BUN_VERSION}/bun-linux-aarch64.zip" \
 && echo "${BUN_SHA256}  /tmp/bun.zip" | sha256sum --check \
 && unzip -j /tmp/bun.zip '*/bun' -d /usr/local/bin \
 && ln -s bun /usr/local/bin/bunx \
 && rm /tmp/bun.zip

RUN npm install -g --no-audit --no-fund "pnpm@${PNPM_VERSION}" \
 && npm cache clean --force

COPY reanyphone.sh /etc/profile.d/reanyphone.sh
ENV BASH_ENV=/etc/profile.d/reanyphone.sh
# Inside proot every process is root already; apt must not try to switch to its own user.
RUN echo 'APT::Sandbox::User "root";' > /etc/apt/apt.conf.d/01reanyphone \
 && fc-cache -f \
 && rm -rf /root/.npm /root/.cache /tmp/*

FROM base AS opencode
ARG OPENCODE_VERSION
# Only the native program: the @opencode/cli package would bring a copy for every platform.
RUN npm install -g --prefix /opt/opencode --no-audit --no-fund "@opencode/cli-linux-arm64@${OPENCODE_VERSION}" \
 && ln -s /opt/opencode/lib/node_modules/@opencode/cli-linux-arm64/bin/opencode /usr/local/bin/opencode \
 && npm cache clean --force && rm -rf /root/.npm /tmp/*

FROM base AS deepseek
ARG DSH_VERSION
RUN npm install -g --prefix /opt/deepseek --no-audit --no-fund "@deepseek-ai/dsh@${DSH_VERSION}" \
 && ln -s /opt/deepseek/bin/dsh /usr/local/bin/dsh \
 && npm cache clean --force && rm -rf /root/.npm /tmp/*

FROM base AS whisper-build
ARG WHISPER_VERSION
RUN apt-get update && apt-get install -y --no-install-recommends cmake && rm -rf /var/lib/apt/lists/*
RUN git clone --depth 1 --branch "${WHISPER_VERSION}" https://github.com/ggml-org/whisper.cpp /src
# One build for every arm64 phone: the CPU variant that fits is chosen when the program starts.
RUN cmake -S /src -B /build -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX=/opt/whisper \
      -DCMAKE_INSTALL_RPATH='$ORIGIN/../lib' -DBUILD_SHARED_LIBS=ON \
      -DGGML_NATIVE=OFF -DGGML_BACKEND_DL=ON -DGGML_CPU_ALL_VARIANTS=ON -DGGML_OPENMP=OFF \
      -DWHISPER_BUILD_TESTS=OFF -DWHISPER_BUILD_EXAMPLES=ON -DWHISPER_BUILD_SERVER=ON \
 && cmake --build /build -j"$(nproc)" \
 && cmake --install /build \
 && mkdir -p /opt/whisper/share \
 && cp /src/samples/jfk.wav /opt/whisper/share/ \
 && cp /src/LICENSE /opt/whisper/share/LICENSE

FROM base AS whisper
ARG SHERPA_ONNX_VERSION
COPY --from=whisper-build /opt/whisper /opt/whisper
COPY speech/ /opt/speech/
RUN npm install --prefix /opt/speech --no-audit --no-fund --omit=dev "sherpa-onnx-node@${SHERPA_ONNX_VERSION}" \
 && npm cache clean --force && rm -rf /root/.npm /tmp/* \
 && chmod +x /opt/speech/bin/* \
 && ln -s /opt/whisper/bin/whisper-cli /usr/local/bin/whisper-cli \
 && ln -s /opt/whisper/bin/whisper-server /usr/local/bin/whisper-server \
 && ln -s /opt/speech/bin/gigaam /usr/local/bin/gigaam
