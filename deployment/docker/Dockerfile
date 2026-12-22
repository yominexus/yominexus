# YN -->
FROM rclone/rclone:1.75.1 AS rclone
# YN <--

FROM eclipse-temurin:25.0.5.1_2-jdk-noble AS build

ARG TACHIDESK_ABORT_HANDLER_DOWNLOAD_URL

# build abort handler
# YN -->
RUN mkdir -p /abort-handler && if [ -n "$TACHIDESK_ABORT_HANDLER_DOWNLOAD_URL" ]; then \
      apt-get update && \
      apt-get -y install -y curl gcc && \
      cd /tmp && \
      curl "$TACHIDESK_ABORT_HANDLER_DOWNLOAD_URL" -O && \
      gcc -fPIC -I$JAVA_HOME/include -I$JAVA_HOME/include/linux -shared catch_abort.c -lpthread -o /abort-handler/catch_abort.so && \
      rm -f catch_abort.c && \
      apt-get -y purge gcc --auto-remove && \
      apt-get clean && \
      rm -rf /var/lib/apt/lists/* || exit 1; \
    fi
# YN <--

FROM eclipse-temurin:25.0.5.1_2-jre-noble

ARG TARGETPLATFORM
ARG TACHIDESK_KCEF=y # y or n, leave empty for auto-detection
ARG TACHIDESK_KCEF_RELEASE_URL

# Install envsubst from GNU's gettext project
# install unzip to unzip the server-reference.conf from the jar
# Install tini for a tiny init system (handles orphan processes for graceful restart)
RUN apt-get update && \
    apt-get -y install -y curl gettext-base unzip tini ca-certificates p11-kit && \
    /usr/bin/p11-kit extract --format=java-cacerts --filter=certificates --overwrite --purpose server-auth $JAVA_HOME/lib/security/cacerts && \
    apt-get clean && \
    rm -rf /var/lib/apt/lists/*

# YN -->
# rclone CLI: required inside the app image so archival durability verification and
# signed-link generation (`rclone lsjson` / `rclone link`) run against the remote
# directly instead of through the FUSE mount served by the compose sidecar. Copying
# from the pinned official multi-platform image avoids an unauthenticated build-time
# binary download and keeps the app and sidecar on the same rclone version.
COPY --from=rclone /usr/local/bin/rclone /usr/local/bin/rclone
RUN rclone version

COPY --chmod=755 deployment/docker/scripts/kcef_download.sh /root/kcef_download.sh
# YN <--

# install CEF dependencies
# fonts are for asian characters: https://unix.stackexchange.com/a/149368
RUN if [ "$TACHIDESK_KCEF" = "y" ] || ([ "$TACHIDESK_KCEF" = "" ] && ([ "$TARGETPLATFORM" = "linux/amd64" ] || [ "$TARGETPLATFORM" = "linux/arm64" ])); then \
      apt-get update && \
      apt-get -y install --no-install-recommends -y libxss1 libxext6 libxrender1 libxcomposite1 libxdamage1 libxkbcommon0 libxtst6 libxcursor1 \
          libglib2.0-0t64 libnss3 libdbus-1-3 libpango-1.0-0 libcairo2 libasound2t64 \
          libatk-bridge2.0-0t64 libcups2t64 libdrm2 libgbm1 libegl1 xvfb \
          fonts-arphic-ukai fonts-arphic-uming fonts-ipafont-mincho fonts-ipafont-gothic fonts-unfonts-core \
          curl jq gawk findutils && \
      /root/kcef_download.sh "$TACHIDESK_KCEF_RELEASE_URL" "$TARGETPLATFORM" && \
      apt-get clean && \
      rm -rf /var/lib/apt/lists/* || exit 1; \
    fi

# YN -->
COPY --from=build /abort-handler/ /opt/
# YN <--

# Create a user to run as
# .X11-unix must be created by root
# Ubuntu exposes libgluegen_rt.so as libgluegen2_rt.so for some reason, so rename it
# JCEF (or Java?) also does not search /usr/lib/jni, so copy them over into one it will search
RUN userdel -r ubuntu && \
    groupadd --gid 1000 suwayomi && \
    useradd  --uid 1000 --gid suwayomi --no-log-init -G audio,video suwayomi && \
    mkdir -p /home/suwayomi/.local/share/Tachidesk && \
    if command -v Xvfb; then \
      mkdir /tmp/.X11-unix && chmod 1777 /tmp/.X11-unix; \
    fi

# YN -->
COPY --chmod=755 deployment/docker/scripts/create_server_conf.sh /home/suwayomi/create_server_conf.sh
COPY --chmod=755 deployment/docker/scripts/startup_script.sh /home/suwayomi/startup_script.sh
COPY build/YomiNexus.jar /home/suwayomi/startup/tachidesk_latest.jar

RUN chmod 777 -R /home/suwayomi && \
    chown -R suwayomi:suwayomi /home/suwayomi

LABEL org.opencontainers.image.title="YomiNexus" \
      org.opencontainers.image.licenses="MPL-2.0"
# YN <--

ENV HOME=/home/suwayomi
# Memory freed by the JDK's native code (image decoding, zlib) otherwise stays in glibc's per-thread arenas and the
# server's memory keeps growing: limit the arenas, and have the JVM give freed native memory back every minute.
# G1 also keeps up to 70% of the heap empty, and only shrinks it at the end of a GC cycle, which may not come for hours
# once a library update is over: keep at most 30% empty, and run a cycle after 5 minutes without any.
# JDK_JAVA_OPTIONS takes precedence over JAVA_TOOL_OPTIONS, so redefine it to change this.
ENV MALLOC_ARENA_MAX=2 \
    JDK_JAVA_OPTIONS="-XX:TrimNativeHeapInterval=60000 -XX:G1PeriodicGCInterval=300000 -XX:MaxHeapFreeRatio=30 -XX:MinHeapFreeRatio=10"
WORKDIR /home/suwayomi
USER suwayomi
EXPOSE 4567

ENTRYPOINT ["tini", "--"]
CMD ["/home/suwayomi/startup_script.sh"]

# vim: set ft=dockerfile:
