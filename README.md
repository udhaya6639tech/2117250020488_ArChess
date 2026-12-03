# AR_CHESS_JAVA

**AR CHESS – Augmented Reality Chess Game**

`AR_CHESS_JAVA` is a Java 21 desktop application (`AR_CHESS_JAVA.jar`) packaged with a headless X11 + VNC + noVNC Docker setup so it can be deployed on Render and accessed directly in any modern web browser.

---

## Accessing the Live App

Once deployed (or running locally in Docker), open your service URL in a browser:

- **Root URL (`/`):** Automatically redirects to `vnc.html?autoconnect=true&resize=scale` and connects to the live desktop session.
- **Direct noVNC URL:** `<your-render-url>/vnc.html?autoconnect=true`

No VNC password is required. The application runs on a virtual `1280x800` (`24`-bit) Xvfb display managed by Fluxbox.

---

## Deploying on Render

1. Go to [Render Dashboard](https://dashboard.render.com/) and click **New +** -> **Web Service**.
2. Connect your GitHub repository: `https://github.com/udhaya6639tech/2117250020488_ArChess`.
3. Configure the service settings:
   - **Name:** `ar-chess-app` (or your preferred name)
   - **Branch:** `main`
   - **Language / Runtime:** `Docker`
   - **Instance Type:** `Free`
4. Add the environment variable:
   - **Key:** `PORT`
   - **Value:** `8080`
5. Click **Create Web Service**. Render will build the `Dockerfile` and start the container. Once the deploy finishes, click the generated `*.onrender.com` URL to launch AR Chess in your browser.

---

## Local Docker Testing

```bash
docker build -t ar-chess-app .
docker run -d --name ar-chess-test -p 8080:8080 ar-chess-app
```

Then open `http://localhost:8080/` in your browser.

To stop and remove the test container:

```bash
docker stop ar-chess-test && docker rm ar-chess-test
```
