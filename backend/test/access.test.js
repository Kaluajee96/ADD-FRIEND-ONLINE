import { test } from 'node:test';
import assert from 'node:assert/strict';
import { WebSocket } from 'ws';
import { createServer } from '../server.js';

test('relay and accounts reject outsiders', async t => {
  const server = createServer({ dbPath: ':memory:' }).listen(0, '127.0.0.1');
  await new Promise(r => server.once('listening', r));
  t.after(() => { server.closeAllConnections(); server.close(); });
  const base = `127.0.0.1:${server.address().port}`;
  const post = (path, body) => fetch(`http://${base}/api/${path}`, { method: 'POST', body: JSON.stringify(body) });
  const { token } = await (await post('register', { username: 'Steve', password: 'long-password' })).json();
  assert.equal((await post('register', { username: 'sTeVe', password: 'long-password' })).status, 409);
  assert.equal((await post('login', { username: 'Steve', password: 'wrong-password' })).status, 401);
  const ws = new WebSocket(`ws://${base}/relay?session=guess`, { headers: { authorization: `Bearer ${token}` } });
  assert.equal(await new Promise(r => ws.on('close', r)), 4003);
});
