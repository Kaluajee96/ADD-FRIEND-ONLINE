# FRIEND online website

This folder contains the responsive Hindi/English static landing page for FRIEND online.

## Preview locally
Open `index.html` in a browser.

## Publish with GitHub Pages
1. Open the repository's **Settings → Pages**.
2. Under **Build and deployment**, set **Source** to **GitHub Actions**.
3. The `.github/workflows/deploy-website.yml` workflow deploys this folder on pushes to `main`.
4. After the workflow succeeds, the website URL appears in the workflow run and in Settings → Pages.

Vercel project creation was not available to the connected account, so GitHub Pages is the configured deployment route.

## Product notes
- Current CI build targets Minecraft Java 1.21.1 and 1.21.11 with Fabric.
- Fabric API is required.
- A compatible FRIEND online WebSocket backend is required; this project does not currently provide a public hosted backend.
- A live two-player Minecraft join still needs final in-game verification.
