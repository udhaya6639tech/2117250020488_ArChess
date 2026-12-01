# AR_CHESS_JAVA

**AR CHESS – Augmented Reality Chess Game** (Phase 1: Java Swing Application Foundation)

## Overview

`AR_CHESS_JAVA` is a pure Java 21 desktop application built with Java Swing and Maven.
Phase 1 establishes the dark-themed Swing UI foundation, screen navigation, and Maven project structure ready for future integration of LWJGL, OpenCV, ONNX Runtime, and `chesslib` in later phases.

## Technology Stack

- **Language:** Java 21
- **GUI Framework:** Java Swing (`JFrame`, `JPanel`, `JLabel`, `JButton`, custom `Graphics2D` painting)
- **3D Graphics:** LWJGL 3.4.0 + OpenGL 3.3 Core (`lwjgl3-awt` 0.2.4) with Swing 2D fallback (`ChessBoardPanel`)
- **Webcam & Hand Tracking:** OpenCV 4.9.0-0 (`org.openpnp:opencv`) + OpenCV DNN ONNX models
- **Build System:** Apache Maven

## ONNX Hand Tracking Models (OpenCV Zoo)

Stored in `src/main/resources/models/`:
- **`palm_detection_mediapipe_2023feb.onnx`**
  - **Source:** https://huggingface.co/opencv/palm_detection_mediapipe (OpenCV Zoo)
  - **License:** Apache-2.0
- **`handpose_estimation_mediapipe_2023feb.onnx`**
  - **Source:** https://huggingface.co/opencv/handpose_estimation_mediapipe (OpenCV Zoo)
  - **License:** Apache-2.0

## Project Structure

```text
AR_CHESS_JAVA/
|-- pom.xml
|-- README.md
|-- src/
    |-- main/
        |-- java/
            |-- com/
                |-- archess/
                    |-- Main.java
                    |-- ui/
                        |-- WelcomeFrame.java
                        |-- GameFrame.java
                        |-- ControlPanel.java
                        |-- StatusPanel.java
        |-- resources/
```

## Phase 1 Features

- **Welcome Screen (`WelcomeFrame`):**
  - Dark navy theme with `AR CHESS` header and subtitle
  - Custom-painted 8x8 decorative chessboard with vector chess silhouettes and AR reticle
  - `Start Game` and `Exit` action buttons (`ControlPanel`)
  - Footer status (`READY TO START`) and technology stack (`StatusPanel`)
- **Game Initialization Placeholder (`GameFrame`):**
  - Displays `"AR CHESS GAME INITIALIZATION"` and `"Phase 1 completed – Swing interface is running."`
  - Includes a `Back to Home` button to return to `WelcomeFrame`

## Build & Run

### Using Maven

```bash
mvn clean compile
mvn package
java -jar target/AR_CHESS_JAVA-1.0.0.jar
```

### Opening in Eclipse IDE

1. Open **Eclipse IDE**.
2. Go to **File -> Import... -> Maven -> Existing Maven Projects**.
3. Browse to `C:\Users\DELL\Desktop\AR_CHESS_JAVA` and click **Finish**.
4. Right-click `Main.java` -> **Run As -> Java Application** (or right-click the project -> **Run As -> Maven build...**).
