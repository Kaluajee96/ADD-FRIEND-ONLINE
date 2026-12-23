# ADD FRIEND — Minecraft Mod

A Fabric client mod for Minecraft Java that helps registered players discover each other by username, preview their real Minecraft skin, send friend requests and invite accepted friends to play.

## Current compatibility
- Minecraft Java 1.21.1 (Fabric)
- Minecraft Java 1.21.11 (Fabric)
- Java 21
- Fabric API is required.

## Player directory and privacy
- The Players tab lists accounts that have registered with and connected to the same FRIEND online backend.
- The directory shows Minecraft username, online/in-game/offline status and the player's current Java skin head.
- Enter at least two username characters to search registered accounts.
- The mod does **not** track downloads or identify people who only downloaded the JAR. A player appears after they register and connect to the same backend.
- Only the public Minecraft username and presence are shown in the directory. Account passwords remain private and are never sent through the player directory.
- Minecraft skin lookup uses Mojang's username-to-UUID profile service and Minecraft's skin provider.

## Download
The successful main-branch build publishes direct JAR files to the `latest` prerelease:
- [Minecraft 1.21.1 JAR](https://github.com/Kaluajee96/ADD-FRIEND-ONLINE/releases/download/latest/friend-online-fabric-0.1.0+mc1.21.1.jar)
- [Minecraft 1.21.11 JAR](https://github.com/Kaluajee96/ADD-FRIEND-ONLINE/releases/download/latest/friend-online-fabric-0.1.0+mc1.21.11.jar)

These are direct file URLs. The website's Download buttons use the same URLs so players do not have to open the repository or Actions page.

## Build
GitHub Actions builds the mod for both supported versions and uploads the JAR artifacts. After both matrix builds pass, the `release` job refreshes the direct downloadable JAR assets in the `latest` prerelease.

Local build (JDK 21 and Gradle 9.2.1):

```bash
gradle build -Pmc=1.21.1
gradle build -Pmc=1.21.11
```

## Install
1. Install Fabric Loader and Fabric API for the exact Minecraft version.
2. Put the matching FRIEND online JAR in the same instance's `mods` folder.
3. Launch Minecraft and open **ADD FRIEND** from the title or pause screen.
4. Enter the address of a compatible FRIEND online backend, choose a username and password, then register.
5. Search for a player's username in **Players** and select **Add**.

The password protects account ownership. It is not the player's Microsoft/Minecraft password.

## Backend
The WebSocket backend lives in `backend/` and includes the control socket, registered-player directory and world relay. It must be hosted on a public HTTPS/WSS endpoint for players on different networks.

### Deploy on Render
A Render Blueprint is included at the repository root as `render.yaml`. In Render, create a **Blueprint** from this repository and review the proposed `friend-online-ws` Docker web service before deploying.

- The Blueprint uses `backend/Dockerfile` and mounts a persistent disk at `/data` for the SQLite account database.
- The configured Starter web-service plan and persistent disk are paid Render resources. Review current pricing and billing in Render before accepting the Blueprint.
- After deployment, copy the service's `https://...onrender.com` URL into the mod's Backend URL field. The client uses HTTPS for account requests and WSS for `/ws` and `/relay`.
- Keep the disk attached. Without persistent storage, the SQLite account database can be lost when the service restarts or redeploys.

The existing REST-only service in `server/src/index.js` exposes `/v1/*` routes but does not implement the WebSocket `/ws` and `/relay` protocol required by this Fabric mod. Use the new `backend/` service for this mod.

Local development:

```bash
cd backend
npm install
npm start
```

Set `PORT`, `DB_PATH` and `TRUST_PROXY=1` as appropriate for your hosting platform. Keep the database persistent and protect credentials and server logs.

## Playing together
- Host: open a singleplayer world, pause, open **ADD FRIEND**, then send a World invite to an accepted friend.
- Guest: open **ADD FRIEND** from the title screen, go to Invites and accept the pending invite.
- Both players need the same mod version, Fabric API and access to the same compatible backend.

## Project links
- Website: https://kaluajee96.github.io/FRIEND-online-website/
- Source: https://github.com/Kaluajee96/ADD-FRIEND-ONLINE
- Website repository: https://github.com/Kaluajee96/FRIEND-online-website

A live two-player Minecraft join still needs final in-game verification before a public Modrinth release.
