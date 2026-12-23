import { test } from 'node:test';
import assert from 'node:assert/strict';
import { WebSocket } from 'ws';
import { createServer } from '../server.js';

function client(base, token) {
  const ws = new WebSocket(`ws://${base}/ws`, {
    headers: { authorization: `Bearer ${token}` }
  });
  const queue = [];
  const waiters = [];

  ws.on('message', raw => {
    const message = JSON.parse(raw.toString());
    const index = waiters.findIndex(waiter => waiter.predicate(message));
    if (index >= 0) {
      const waiter = waiters.splice(index, 1)[0];
      clearTimeout(waiter.timer);
      waiter.resolve(message);
    } else {
      queue.push(message);
    }
  });

  return {
    ws,
    ready: new Promise((resolve, reject) => {
      ws.once('open', resolve);
      ws.once('error', reject);
    }),
    waitFor(type, predicate = () => true) {
      const index = queue.findIndex(message => message.type === type && predicate(message));
      if (index >= 0) return Promise.resolve(queue.splice(index, 1)[0]);
      return new Promise((resolve, reject) => {
        const waiter = { predicate: message => message.type === type && predicate(message), resolve, reject };
        waiter.timer = setTimeout(() => {
          const i = waiters.indexOf(waiter);
          if (i >= 0) waiters.splice(i, 1);
          reject(new Error(`Timed out waiting for ${type}`));
        }, 5000);
        waiters.push(waiter);
      });
    }
  };
}

test('registered players appear in the directory and username search', async t => {
  const server = createServer({ dbPath: ':memory:' }).listen(0, '127.0.0.1');
  await new Promise(resolve => server.once('listening', resolve));
  const base = `127.0.0.1:${server.address().port}`;
  t.after(() => { server.closeAllConnections(); server.close(); });

  const register = async username => {
    const response = await fetch(`http://${base}/api/register`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ username, password: 'secure-test-password' })
    });
    assert.equal(response.status, 200);
    return (await response.json()).token;
  };

  const alpha = client(base, await register('AlphaUser'));
  await alpha.ready;
  await alpha.waitFor('players');

  const beta = client(base, await register('BetaUser'));
  await beta.ready;
  const directory = await beta.waitFor('players');
  const found = directory.players.find(player => player.name === 'AlphaUser');
  assert.ok(found, 'registered user should be visible');
  assert.equal(found.status, 'online');
  assert.equal(found.friend, false);

  beta.ws.send(JSON.stringify({ type: 'search', query: 'Al' }));
  const search = await beta.waitFor('search');
  assert.equal(search.players.length, 1);
  assert.equal(search.players[0].name, 'AlphaUser');
  assert.equal(search.players[0].status, 'online');

  await alpha.waitFor('player.status', message => message.name === 'BetaUser');

  const gamma = client(base, await register('GammaUser'));
  await gamma.ready;
  const gammaDirectory = await gamma.waitFor('players');
  assert.ok(gammaDirectory.players.some(player => player.name === 'AlphaUser'));
  const liveUpdate = await alpha.waitFor('player.status', message => message.name === 'GammaUser');
  assert.equal(liveUpdate.status, 'online');
  assert.equal(liveUpdate.friend, false);

  alpha.ws.close();
  beta.ws.close();
  gamma.ws.close();
});
