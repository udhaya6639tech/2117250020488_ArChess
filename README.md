# AR CHESS – Play Chess in the Real World

**Play Chess in the Real World. Control Every Move with Your Hands.**

AR CHESS is a Java 21 3D Augmented Reality Chess application available in two preserved editions:

1. **Browser Edition (TeaVM + GitHub Pages)** — Play directly in Chrome or Edge without installing Java:
   - Live URL: `https://udhaya6639tech.github.io/2117250020488_ArChess/`
2. **Original Desktop Edition (`AR_CHESS_JAVA.jar`)** — Java 21 Swing + LWJGL/Software 3D + OpenCV ONNX hand-tracking desktop application (`src/main/java/com/archess/`).

---

## Architecture & Java-First Design

- **Shared Chess Engine (`com.archess.engine`):** Full FIDE rules (legal move validation, check, checkmate, stalemate/draw, castling, en passant, pawn promotion, undo/restart).
- **Shared 3D Software Renderer (`com.archess.graphics.software`):** Z-buffered Blinn-Phong 3D rasterizer rendering the 8×8 chessboard (with square thickness and pedestal base) and all 32 sculpted chess pieces.
- **Browser Module (`archess-web/`):** Compiled from Java 21 to browser-executable output via **TeaVM 0.13.1**. Uses minimal HTML (`index.html`) and CSS (`styles.css`) with zero manually authored JavaScript application logic.
- **Browser Webcam Hand Tracking (`WebHandTracker.java`):** Uses `navigator.mediaDevices.getUserMedia` via TeaVM JSO to capture mirrored frames into Java, segment skin-tone hand regions in YCbCr color space, track the fingertip virtual cursor, and detect pinch-to-select/drag/release—including background tracking when the camera preview is hidden.

---

## Building Locally

### Browser Edition (TeaVM)

```bash
mvn -f archess-web/pom.xml clean process-classes
```

Output is generated in `archess-web/target/teavm-web/`. Serve it with any static HTTP server (e.g. `jwebserver -p 8899 -d archess-web/target/teavm-web`) and open `http://localhost:8899/`.

### Original Desktop Edition

```bash
mvn clean package
java -jar target/AR_CHESS_JAVA.jar
```
