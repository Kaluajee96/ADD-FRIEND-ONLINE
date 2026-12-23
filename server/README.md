# FRIEND online backend

Node.js 20+ / Express / PostgreSQL. This first backend provides FRIEND online accounts, friend requests, presence heartbeats and invite notifications.

## Render deployment
1. Create a Render PostgreSQL database.
2. Create a Render Web Service from this GitHub repository.
3. Set Root Directory to `server`, Build Command to `npm install`, Start Command to `npm start`.
4. Add `DATABASE_URL` (Render PostgreSQL Internal Database URL) and `JWT_SECRET` (long random secret, 32+ characters) as environment variables.
5. Deploy and test `https://YOUR-SERVICE.onrender.com/health`.

## Endpoints
- POST `/v1/register` `{ "username": "Player123", "password": "at-least-10-chars" }`
- POST `/v1/login` `{ "username": "Player123", "password": "..." }`
- GET `/v1/me`
- GET `/v1/friends`
- POST `/v1/friends/request` `{ "friendName": "Friend123" }`
- POST `/v1/friends/accept` `{ "requestId": "1" }`
- DELETE `/v1/friends/:username`
- POST `/v1/presence` (heartbeat about every 30 seconds)
- POST `/v1/invites` `{ "target": "Friend123", "worldMode": "singleplayer" }`
- GET `/v1/invites`
- POST `/v1/invites/:id/accept`

Authenticated endpoints require `Authorization: Bearer TOKEN`.

## Limitations
This is not yet a complete multiplayer service. It does not implement verified Minecraft identity, live push notifications, encrypted relay, NAT traversal, or remote world joining. Invite routes store notifications only. Do not collect Microsoft/Mojang passwords. Use separate FRIEND online accounts.
