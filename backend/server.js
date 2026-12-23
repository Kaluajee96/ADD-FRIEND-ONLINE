import http from 'node:http';
import crypto from 'node:crypto';
import { promisify } from 'node:util';
import { DatabaseSync } from 'node:sqlite';
import { WebSocketServer } from 'ws';

const scrypt = promisify(crypto.scrypt);
const NAME = /^[A-Za-z0-9_]{3,16}$/;
const TOKEN_TTL = 30 * 864e5;
const sha = s => crypto.createHash('sha256').update(s).digest('hex');
const id = () => crypto.randomBytes(16).toString('hex');

export function createServer({ dbPath = 'friend.db', inviteTtlMs = 120_000, maxStreams = 4, trustProxy = false } = {}) {
  const db = new DatabaseSync(dbPath);
  db.exec(`
    CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY, name TEXT UNIQUE COLLATE NOCASE, salt BLOB, hash BLOB);
    CREATE TABLE IF NOT EXISTS tokens(hash TEXT PRIMARY KEY, user INTEGER, expires INTEGER);
    CREATE TABLE IF NOT EXISTS friends(a INTEGER, b INTEGER, PRIMARY KEY(a,b));
    CREATE TABLE IF NOT EXISTS requests(src INTEGER, dst INTEGER, PRIMARY KEY(src,dst));
    CREATE TABLE IF NOT EXISTS blocks(src INTEGER, dst INTEGER, PRIMARY KEY(src,dst));`);
  const q = (sql, ...a) => db.prepare(sql).all(...a);
  const one = (sql, ...a) => db.prepare(sql).get(...a);
  const run = (sql, ...a) => db.prepare(sql).run(...a);

  const online = new Map();   // userId -> {ws, status}
  const sessions = new Map(); // hostId -> {id, allowed:Set}
  const invites = new Map();  // inviteId -> {from,to,kind,address,session,expires}
  const streams = new Map();  // streamId -> {host, guest, guestWs, hostWs, buffer, size, timer}
  const hits = new Map();

  const limited = (key, max, windowMs) => {
    const now = Date.now(), h = hits.get(key);
    if (!h || now > h.reset) { hits.set(key, { n: 1, reset: now + windowMs }); return false; }
    return ++h.n > max;
  };
  const userOf = req => {
    const m = /^Bearer ([a-f0-9]{32})$/.exec(req.headers.authorization || '');
    return m && one('SELECT u.id, u.name FROM tokens t JOIN users u ON u.id=t.user WHERE t.hash=? AND t.expires>?', sha(m[1]), Date.now());
  };
  const byName = n => typeof n === 'string' && one('SELECT id, name FROM users WHERE name=?', n);
  const nameOf = uid => one('SELECT name FROM users WHERE id=?', uid)?.name;
  const areFriends = (a, b) => !!one('SELECT 1 FROM friends WHERE a=? AND b=?', a, b);
  const blocked = (a, b) => !!one('SELECT 1 FROM blocks WHERE (src=? AND dst=?) OR (src=? AND dst=?)', a, b, b, a);

  const send = (uid, msg) => { const c = online.get(uid); if (c?.ws.readyState === 1) c.ws.send(JSON.stringify(msg)); };
  const state = uid => send(uid, {
    type: 'state', me: nameOf(uid),
    friends: q('SELECT u.id, u.name FROM friends f JOIN users u ON u.id=f.b WHERE f.a=? ORDER BY u.name', uid)
      .map(f => ({ name: f.name, status: online.get(f.id)?.status ?? 'offline' })),
    requests: q('SELECT u.name FROM requests r JOIN users u ON u.id=r.src WHERE r.dst=?', uid).map(r => r.name),
    blocked: q('SELECT u.name FROM blocks b JOIN users u ON u.id=b.dst WHERE b.src=?', uid).map(r => r.name),
    invites: [...invites].filter(([, i]) => i.to === uid && i.expires > Date.now())
      .map(([iid, i]) => ({ id: iid, from: nameOf(i.from), kind: i.kind }))
  });
  const presence = (uid, status) => {
    for (const { a } of q('SELECT a FROM friends WHERE b=?', uid)) {
      send(a, { type: 'presence', name: nameOf(uid), status }); state(a);
    }
  };
  const playerRows = (viewerId, query = '') => {
    const users = query
      ? q('SELECT id, name FROM users WHERE id<>? AND substr(LOWER(name),1,length(?))=LOWER(?) ORDER BY name LIMIT 100', viewerId, query, query)
      : q('SELECT id, name FROM users WHERE id<>? ORDER BY name LIMIT 300', viewerId);
    return users.filter(u => !blocked(viewerId, u.id)).map(u => ({
      name: u.name,
      status: online.get(u.id)?.status ?? 'offline',
      friend: areFriends(viewerId, u.id),
      incomingRequest: !!one('SELECT 1 FROM requests WHERE src=? AND dst=?', u.id, viewerId),
      outgoingRequest: !!one('SELECT 1 FROM requests WHERE src=? AND dst=?', viewerId, u.id)
    }));
  };
  const broadcastPlayerStatus = (uid, status) => {
    const name = nameOf(uid);
    for (const viewerId of online.keys()) {
      if (viewerId !== uid && !blocked(viewerId, uid)) {
        send(viewerId, {
          type: 'player.status',
          name,
          status,
          friend: areFriends(viewerId, uid),
          incomingRequest: !!one('SELECT 1 FROM requests WHERE src=? AND dst=?', uid, viewerId),
          outgoingRequest: !!one('SELECT 1 FROM requests WHERE src=? AND dst=?', viewerId, uid)
        });
      }
    }
  };
  const closeStream = sid => {
    const s = streams.get(sid); if (!s) return;
    streams.delete(sid); clearTimeout(s.timer);
    s.guestWs.close(); s.hostWs?.close();
  };
  const endSession = hostId => {
    sessions.delete(hostId);
    for (const [sid, s] of streams) if (s.host === hostId) closeStream(sid);
    for (const [iid, i] of invites) if (i.from === hostId && i.kind === 'world') { invites.delete(iid); state(i.to); }
  };
  const revoke = (a, b) => {
    sessions.get(a)?.allowed.delete(b); sessions.get(b)?.allowed.delete(a);
    for (const [sid, s] of streams) if ((s.host === a && s.guest === b) || (s.host === b && s.guest === a)) closeStream(sid);
    for (const [iid, i] of invites) if ((i.from === a && i.to === b) || (i.from === b && i.to === a)) invites.delete(iid);
  };
  const befriend = (a, b) => {
    run('INSERT OR IGNORE INTO friends VALUES(?,?)', a, b); run('INSERT OR IGNORE INTO friends VALUES(?,?)', b, a);
    run('DELETE FROM requests WHERE (src=? AND dst=?) OR (src=? AND dst=?)', a, b, b, a);
  };
  const unfriend = (a, b) => {
    run('DELETE FROM friends WHERE (a=? AND b=?) OR (a=? AND b=?)', a, b, b, a);
    run('DELETE FROM requests WHERE (src=? AND dst=?) OR (src=? AND dst=?)', a, b, b, a);
    revoke(a, b);
  };

  const fail = message => { throw new Error(message); };
  const handlers = {
    status(me, m) {
      const c = online.get(me.id), s = m.status === 'in-game' ? 'in-game' : 'online';
      if (c.status !== s) { c.status = s; presence(me.id, s); broadcastPlayerStatus(me.id, s); }
    },
    'players.list'(me) {
      send(me.id, { type: 'players', players: playerRows(me.id) });
    },
    search(me, m) {
      const p = String(m.query ?? '').replace(/[^A-Za-z0-9_]/g, '').trim();
      if (p.length < 2) fail('Enter at least 2 username characters');
      send(me.id, { type: 'search', players: playerRows(me.id, p) });
    },
    'friend.request'(me, m, t) {
      if (areFriends(me.id, t.id)) fail('Already friends');
      if (blocked(me.id, t.id)) fail('User not found');
      if (one('SELECT 1 FROM requests WHERE src=? AND dst=?', t.id, me.id)) befriend(me.id, t.id);
      else run('INSERT OR IGNORE INTO requests VALUES(?,?)', me.id, t.id);
      send(me.id, { type: 'info', message: 'Request sent to ' + t.name });
    },
    'friend.accept'(me, m, t) {
      if (!one('SELECT 1 FROM requests WHERE src=? AND dst=?', t.id, me.id)) fail('No such request');
      befriend(me.id, t.id);
    },
    'friend.decline'(me, m, t) { run('DELETE FROM requests WHERE src=? AND dst=?', t.id, me.id); },
    'friend.remove'(me, m, t) { unfriend(me.id, t.id); },
    block(me, m, t) { unfriend(me.id, t.id); run('INSERT OR IGNORE INTO blocks VALUES(?,?)', me.id, t.id); },
    unblock(me, m, t) { run('DELETE FROM blocks WHERE src=? AND dst=?', me.id, t.id); },
    'host.start'(me) {
      if (!sessions.has(me.id)) sessions.set(me.id, { id: id(), allowed: new Set() });
    },
    'host.stop'(me) { endSession(me.id); },
    'invite.send'(me, m, t) {
      if (!areFriends(me.id, t.id) || !online.has(t.id)) fail(t.name + ' is not an online friend');
      const kind = m.kind === 'server' ? 'server' : 'world';
      const invite = { from: me.id, to: t.id, kind, expires: Date.now() + inviteTtlMs };
      if (kind === 'world') invite.session = sessions.get(me.id)?.id ?? fail('Open your world first');
      else {
        if (!/^[A-Za-z0-9.\-:\[\]]{1,255}$/.test(m.address ?? '')) fail('Invalid server address');
        invite.address = m.address;
      }
      for (const [iid, i] of invites) if (i.from === me.id && i.to === t.id) invites.delete(iid);
      invites.set(id(), invite);
      send(t.id, { type: 'info', message: me.name + ' invited you' });
      send(me.id, { type: 'info', message: 'Invite sent to ' + t.name });
    },
    'invite.accept'(me, m) {
      const i = invites.get(m.id);
      if (!i || i.to !== me.id || i.expires < Date.now()) fail('Invite expired');
      invites.delete(m.id);
      if (i.kind === 'server') return send(me.id, { type: 'join', kind: 'server', address: i.address });
      const s = sessions.get(i.from);
      if (!s || s.id !== i.session) fail('The host closed the world');
      s.allowed.add(me.id);
      send(me.id, { type: 'join', kind: 'world', session: s.id });
    },
    'invite.decline'(me, m) { if (invites.get(m.id)?.to === me.id) invites.delete(m.id); }
  };
  const needsTarget = new Set(['friend.request', 'friend.accept', 'friend.decline', 'friend.remove', 'block', 'unblock', 'invite.send']);

  function control(ws, me) {
    online.get(me.id)?.ws.close(4000, 'replaced');
    endSession(me.id);
    online.set(me.id, { ws, status: 'online' });
    presence(me.id, 'online'); state(me.id);
    send(me.id, { type: 'players', players: playerRows(me.id) });
    broadcastPlayerStatus(me.id, 'online');
    ws.on('message', data => {
      try {
        if (limited('ws' + me.id, 40, 10_000)) fail('Slow down');
        const m = JSON.parse(data);
        if (!Object.hasOwn(handlers, m.type)) fail('Unknown message');
        let target;
        if (needsTarget.has(m.type)) {
          target = byName(m.name);
          if (!target || target.id === me.id) fail('User not found');
        }
        handlers[m.type](me, m, target);
        if (m.type !== 'search') { state(me.id); if (target) state(target.id); }
      } catch (e) { send(me.id, { type: 'error', message: e.message }); }
    });
    ws.on('close', () => {
      if (online.get(me.id)?.ws !== ws) return;
      online.delete(me.id); endSession(me.id); presence(me.id, 'offline'); broadcastPlayerStatus(me.id, 'offline');
    });
  }

  // Forward one direction, pausing the source while the destination is slow.
  const forward = (from, to, data) => {
    from.pause(); to.send(data, { binary: true }, () => from.resume());
  };
  function guestStream(ws, me, sessionId) {
    const entry = [...sessions].find(([, s]) => s.id === sessionId && s.allowed.has(me.id));
    const count = [...streams.values()].filter(s => s.guest === me.id).length;
    if (!entry || count >= maxStreams) return ws.close(4003, 'forbidden');
    const sid = id(), s = { host: entry[0], guest: me.id, guestWs: ws, buffer: [], size: 0 };
    s.timer = setTimeout(() => closeStream(sid), 10_000);
    streams.set(sid, s);
    ws.on('message', d => {
      if (s.hostWs) return forward(ws, s.hostWs, d);
      s.buffer.push(d);
      if ((s.size += d.length) > 1 << 20) closeStream(sid);
    });
    ws.on('close', () => closeStream(sid));
    send(s.host, { type: 'relay.open', stream: sid, session: sessionId });
  }
  function hostStream(ws, me, sid) {
    const s = streams.get(sid);
    if (!s || s.host !== me.id || s.hostWs) return ws.close(4003, 'forbidden');
    clearTimeout(s.timer); s.hostWs = ws;
    ws.on('message', d => forward(ws, s.guestWs, d));
    ws.on('close', () => closeStream(sid));
    for (const d of s.buffer) ws.send(d, { binary: true });
    s.buffer = [];
  }

  async function auth(req, res) {
    const reply = (code, body) => { res.writeHead(code, { 'content-type': 'application/json' }); res.end(JSON.stringify(body)); };
    if (req.method === 'GET' && req.url === '/health') return reply(200, { ok: true });
    if (req.method !== 'POST') return reply(404, { error: 'Not found' });
    if (req.url === '/api/logout') {
      const t = (req.headers.authorization || '').slice(7);
      const me = userOf(req);
      if (me) { run('DELETE FROM tokens WHERE hash=?', sha(t)); online.get(me.id)?.ws.close(); }
      return reply(200, { ok: true });
    }
    if (req.url !== '/api/register' && req.url !== '/api/login') return reply(404, { error: 'Not found' });
    const ip = (trustProxy && req.headers['x-forwarded-for']?.split(',').at(-1).trim()) || req.socket.remoteAddress;
    if (limited('auth' + ip, 20, 600_000)) return reply(429, { error: 'Too many attempts, wait 10 minutes' });
    let raw = '';
    for await (const c of req) if ((raw += c).length > 2048) return reply(413, { error: 'Too large' });
    let body; try { body = JSON.parse(raw); } catch { return reply(400, { error: 'Bad JSON' }); }
    const { username, password } = body ?? {};
    if (!NAME.test(username ?? '') || typeof password !== 'string' || password.length < 8 || password.length > 128)
      return reply(400, { error: 'Username: 3-16 letters, digits, _. Password: 8+ characters' });
    let user = one('SELECT * FROM users WHERE name=?', username);
    if (req.url === '/api/register') {
      const salt = crypto.randomBytes(16), hash = await scrypt(password, salt, 64);
      try { run('INSERT INTO users(name,salt,hash) VALUES(?,?,?)', username, salt, hash); }
      catch { return reply(409, { error: 'Username taken' }); }
      user = one('SELECT * FROM users WHERE name=?', username);
    } else {
      const hash = await scrypt(password, user?.salt ?? Buffer.alloc(16), 64);
      if (!user || !crypto.timingSafeEqual(hash, user.hash)) return reply(401, { error: 'Wrong username or password' });
    }
    const token = id();
    run('INSERT INTO tokens VALUES(?,?,?)', sha(token), user.id, Date.now() + TOKEN_TTL);
    reply(200, { token, username: user.name });
  }

  const server = http.createServer((req, res) => auth(req, res).catch(e => { console.error(e); res.writeHead(500).end(); }));
  const wss = new WebSocketServer({ noServer: true, maxPayload: 1 << 20 });
  server.on('upgrade', (req, socket, head) => {
    const me = userOf(req), url = new URL(req.url, 'http://x');
    if (!me || !['/ws', '/relay'].includes(url.pathname)) return socket.end('HTTP/1.1 401 Unauthorized\r\n\r\n');
    wss.handleUpgrade(req, socket, head, ws => {
      ws.on('error', () => ws.terminate());
      ws.alive = true; ws.on('pong', () => ws.alive = true);
      if (url.pathname === '/ws') control(ws, me);
      else if (url.searchParams.has('session')) guestStream(ws, me, url.searchParams.get('session'));
      else hostStream(ws, me, url.searchParams.get('stream'));
    });
  });
  const heartbeat = setInterval(() => {
    for (const ws of wss.clients) { if (!ws.alive && !ws.isPaused) { ws.terminate(); continue; } ws.alive = false; ws.ping(); }
    for (const [iid, i] of invites) if (i.expires < Date.now()) { invites.delete(iid); state(i.to); }
  }, 30_000);
  server.on('close', () => clearInterval(heartbeat));
  return server;
}

if (process.argv[1]?.endsWith('server.js')) {
  const port = Number(process.env.PORT || 8080);
  createServer({ dbPath: process.env.DB_PATH || 'friend.db', trustProxy: process.env.TRUST_PROXY === '1' })
    .listen(port, process.env.HOST || '127.0.0.1', () => console.log('FRIEND online backend on port ' + port));
}
