FROM eclipse-temurin:21-jdk

ENV DEBIAN_FRONTEND=noninteractive \
    DISPLAY=:0

RUN apt-get -o Acquire::Check-Date=false update && apt-get install -y --no-install-recommends \
    xvfb \
    x11vnc \
    novnc \
    websockify \
    fluxbox \
    openjfx \
    libxext6 \
    libxrender1 \
    libxtst6 \
    libxi6 \
    libxrandr2 \
    libxinerama1 \
    libxcursor1 \
    libxxf86vm1 \
    libgl1 \
    libglx-mesa0 \
    libglu1-mesa \
    libgtk-3-0 \
    fonts-dejavu-core \
    && rm -rf /var/lib/apt/lists/*

# Redirect root URL "/" to vnc.html?autoconnect=true
RUN printf '<!DOCTYPE html>\n<html>\n<head>\n  <meta charset="utf-8">\n  <meta http-equiv="refresh" content="0; url=vnc.html?autoconnect=true&resize=scale">\n  <title>AR Chess - noVNC</title>\n</head>\n<body>\n  <p>Redirecting to <a href="vnc.html?autoconnect=true&resize=scale">noVNC</a>...</p>\n</body>\n</html>\n' > /usr/share/novnc/index.html

WORKDIR /app

COPY AR_CHESS_JAVA.jar.part1 AR_CHESS_JAVA.jar.part2 /tmp/
RUN cat /tmp/AR_CHESS_JAVA.jar.part1 /tmp/AR_CHESS_JAVA.jar.part2 > /app/AR_CHESS_JAVA.jar \
    && rm -f /tmp/AR_CHESS_JAVA.jar.part1 /tmp/AR_CHESS_JAVA.jar.part2

RUN cat <<'EOF' > /app/start.sh
#!/usr/bin/env bash
set -e

export DISPLAY=:0
PORT="${PORT:-8080}"

Xvfb :0 -screen 0 1280x800x24 -ac +extension GLX +render -noreset &
sleep 2

fluxbox &
x11vnc -display :0 -forever -shared -rfbport 5900 -nopw -q &
websockify --web=/usr/share/novnc/ "${PORT}" localhost:5900 &

exec java -jar /app/AR_CHESS_JAVA.jar
EOF

RUN chmod +x /app/start.sh

EXPOSE 8080

CMD ["/app/start.sh"]
