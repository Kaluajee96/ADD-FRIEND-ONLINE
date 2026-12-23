# API
HTTPS JSON. `POST /api/register` and `/api/login` take `{username,password}`, return `{token,username}`.
`POST /api/logout` needs `Authorization: Bearer <token>`. `GET /health`.

## Control socket `/ws` (Bearer token)
Client: `status{status}`, `search{query}`, `friend.request|accept|decline|remove{name}`, `block|unblock{name}`,
`host.start`, `host.stop`, `invite.send{name,kind:world|server,address}`, `invite.accept|decline{id}`.
Server: `state{me,friends,requests,blocked,invites}`, `presence{name,status}`, `search{names}`,
`join{kind,session|address}`, `relay.open{stream,session}`, `info{message}`, `error{message}`.

## Relay `/relay` (Bearer token, binary frames)
Guest: `?session=ID` (only after accepting an invite). Host: `?stream=ID` (answering `relay.open`).
Invites expire after 2 minutes. Closing the world, blocking or removing a friend cuts streams.
