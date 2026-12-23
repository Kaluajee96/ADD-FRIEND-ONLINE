# FRIEND online WebSocket backend

This is the backend used by the Fabric mod in `mod/`. It implements the account API, WebSocket control channel, registered-player directory and world relay.

## Protocol
- `POST /api/register` and `POST /api/login` create and authenticate FRIEND online accounts.
- `GET /health` is the health-check endpoint.
- `/ws` is the authenticated WebSocket control connection.
- `/relay` carries the authenticated binary relay stream.
- `players.list` returns registered usernames, relationship flags and online state.
- `search` searches registered usernames by prefix.
- `player.status` is broadcast when a connected player becomes online, in-game or offline.

The Players directory contains registered FRIEND online accounts only. It does not monitor mod downloads. A player is listed after registering and connecting to this backend. Only the public username and status are sent to other clients.

## Local run

Requires Node.js 22.13 or later.

```bash
npm install
HOST=0.0.0.0 PORT=8080 DB_PATH=./friend.db npm start
```

## Render deployment

The repository root contains `render.yaml`. It defines a Docker Web Service using this folder's Dockerfile, with:
- HTTP health check at `/health`
- SQLite database path `/data/friend.db`
- Persistent disk mounted at `/data`

Render persistent disks are paid resources. Review the plan and disk cost before creating the Blueprint. Do not remove the disk after accounts have been created or the database file may no longer be available.

After deployment, enter the service HTTPS URL in the mod. The Java client automatically uses WSS for `/ws` and `/relay`.

## Notes
- Keep the backend on a compatible public host with WebSocket support.
- The mod's account password is separate from a Microsoft/Minecraft account password.
- Do not publish database files, JWT/session secrets or account credentials.
- Test world joining with two real Minecraft clients before sharing the server publicly.
