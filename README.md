# FRIEND online

Fabric client mod (Minecraft 1.21.1 and 1.21.11) plus its backend and relay.

## Status
- Tested: backend accounts, friend request, blocking, invite, and relay (5 MiB both ways) with the real client networking code.
- Compiled by GitHub Actions for Minecraft 1.21.1 and 1.21.11. The mod has not yet been verified in a live two-player Minecraft session.
- Not included: profile icons, per-type notification settings, versions other than the two above.

## Build the JARs
Push this folder to `Kaluajee96/ADD-FRIEND-ONLINE`. Actions > build > download the artifacts.
Local: Gradle 9.2.1 and JDK 21, `gradle build -Pmc=1.21.11`.

## Install
Install Fabric Loader (0.18.4+) and Fabric API, put the matching JAR in `.minecraft/mods`.
Open FRIEND online (main menu or pause menu), enter your backend URL, register.

## Deploy the backend
Needs a host with a domain and HTTPS (a VPS with Caddy, or a host that supports WebSockets).

    cd backend
    docker build -t friend-online .
    docker run -d --restart=always -p 127.0.0.1:8080:8080 -v friend-data:/data -e TRUST_PROXY=1 friend-online
    caddy reverse-proxy --from friends.example.com --to 127.0.0.1:8080

Set TRUST_PROXY=1 only behind your own proxy. All world traffic passes through this server, so watch bandwidth.

## Playing together
Host: enter a world > pause > FRIEND online > World. Guest: from the title screen, Invites > Accept.
The world stays in online mode, so guests need a Minecraft account that passes Mojang's check.
Offline-mode accounts can use the friend list but cannot join a hosted world.
While open, the world is also visible on the host's local network (standard Open to LAN).

## Publish on Modrinth
Only after both JARs load and a real two-player join works. Create a project (Mod, Fabric, client-side),
upload one version per JAR with its matching game version, mark Fabric API as required,
and state in the description which backend the mod connects to and what data it stores.

## Adding a version
Add `versions/<mc>.properties`, a `mod/compat/<mc>/.../Mask.java`, and the version to the workflow matrix.
Minecraft 26.x is unobfuscated (no Yarn) and needs a separate port.
