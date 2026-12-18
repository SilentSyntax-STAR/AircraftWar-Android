import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, rmSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { WebSocket } from 'ws';
import { createService } from './server.mjs';
import { leaderboard, weekStart } from './boards.mjs';
import { rankPlayers } from './matches.mjs';

function removeTemp(dir) {
  const target = path.resolve(dir);
  if (!target.startsWith(path.resolve(tmpdir()) + path.sep + 'aircraftwar-test-')) throw new Error('Invalid cleanup target');
  rmSync(target, { recursive: true, force: true });
}
async function fixture(t, options = {}) {
  const dataDir = mkdtempSync(path.join(tmpdir(), 'aircraftwar-test-'));
  const service = createService({ dataDir, ...options }); const address = await service.listen(0, '127.0.0.1');
  const base = `http://127.0.0.1:${address.port}`;
  t.after(async () => { await service.close(); removeTemp(dataDir); });
  return { base, dataDir };
}
async function register(base, name = '测试飞行员') {
  const r = await fetch(base + '/api/players', { method: 'POST', body: JSON.stringify({ name }) });
  assert.equal(r.status, 201); return r.json();
}
function post(base, route, body, player) {
  return fetch(base + route, { method: 'POST', body: JSON.stringify(body), headers: { 'content-type': 'application/json', ...(player ? { authorization: 'Bearer ' + player.token } : {}) } });
}
async function query(base, query, player) {
  const r = await fetch(base + query, { headers: player ? { authorization: 'Bearer ' + player.token } : {} });
  assert.equal(r.status, 200); return r.json();
}
function peer(base) {
  const ws = new WebSocket(base.replace('http', 'ws') + '/ws');
  const messages = [], waits = [];
  ws.on('message', bytes => {
    const m = JSON.parse(bytes);
    const i = waits.findIndex(w => w.type === m.type && w.predicate(m));
    if (i >= 0) { const [w] = waits.splice(i, 1); clearTimeout(w.timer); w.resolve(m); } else messages.push(m);
  });
  return {
    ws, send: msg => ws.send(JSON.stringify(msg)),
    next(type, predicate = () => true) {
      const i = messages.findIndex(m => m.type === type && predicate(m)); if (i >= 0) return Promise.resolve(messages.splice(i, 1)[0]);
      return new Promise((resolve, reject) => {
        const waiter = { type, predicate, resolve, timer: setTimeout(() => reject(new Error('Timed out waiting for ' + type)), 3000) }; waits.push(waiter);
      });
    }
  };
}
async function group(base, size, options = {}) {
  const clients = Array.from({ length: size }, () => peer(base));
  const ids = (await Promise.all(clients.map(c => c.next('hello')))).map(h => h.id);
  clients[0].send({ type: 'create', name: 'P0', difficulty: 'NORMAL', ...options });
  const room = await clients[0].next('room');
  for (let i = 1; i < size; i++) {
    clients[i].send({ type: 'join', name: 'P' + i, code: room.code });
    await clients[0].next('room', m => m.players.length === i + 1); await clients[i].next('room', m => m.players.length === i + 1);
  }
  return { clients, ids, code: room.code };
}
async function readyAll(clients) {
  clients.forEach(c => c.send({ type: 'ready', ready: true }));
  await clients[0].next('room', m => !m.started && m.players.every(p => p.ready));
  clients[0].send({ type: 'start' });
  const starts = await Promise.all(clients.map(c => c.next('start')));
  assert.ok(starts.every(s => s.matchId === starts[0].matchId)); return starts[0].matchId;
}
function state(client, matchId, score, finished = true, seq = 1) {
  client.send({ type: 'state', matchId, seq, score, hp: finished ? 0 : 100, finished });
}

function fakeTimers() {
  const jobs = [];
  return { jobs, after(fn, delay) { const timer = setTimeout(() => {}, 2147483647); jobs.push({ fn, delay }); return timer; } };
}
test('timed competition waits for the shared deadline even if everyone dies early', async t => {
  let clock = Date.now(), tick; const timers = fakeTimers();
  const { base } = await fixture(t, { now: () => clock, after: timers.after, schedule: fn => { tick = fn; return setInterval(() => {}, 2147483647); } });
  const { clients } = await group(base, 2, { durationSeconds: 60 }); const [a, b] = clients; const id = await readyAll(clients);
  const started = await a.next('room', m => m.started); assert.equal(started.endsAt, clock + 60000);
  state(a, id, 100); state(b, id, 200); await a.next('room', m => m.started && m.players.every(p => p.finished));
  a.send({ type: 'configure', maxPlayers: 3 }); assert.match((await a.next('error')).message, /等候房间/);
  clock += 60000; tick(); await Promise.all(clients.map(c => c.next('time_up')));
  const result = await a.next('result'); await b.next('result'); assert.equal(result.reason, 'TIME_LIMIT'); assert.deepEqual(result.players.map(p => p.score), [200, 100]);
  const waiting = await a.next('room', m => !m.started && m.matchId === id); assert.equal(waiting.durationSeconds, 60); assert.equal(waiting.endsAt, 0);
});

test('deadline accepts one final living-player state, rejects late ordinary scores and isolates rematches', async t => {
  let clock = Date.now(), tick; const timers = fakeTimers();
  const { base } = await fixture(t, { now: () => clock, after: timers.after, schedule: fn => { tick = fn; return setInterval(() => {}, 2147483647); } });
  const { clients } = await group(base, 2, { durationSeconds: 120 }); const [a, b] = clients; const id = await readyAll(clients);
  state(a, id, 50, false); state(b, id, 70, false); await a.next('room', m => m.players.some(p => p.score === 70));
  a.send({ type: 'state', matchId: id, seq: 2, score: 60, hp: 100, finished: true, final: true }); await a.next('error');
  // A delayed server tick still gives both clients time to send their final state.
  clock += 122000; tick(); await Promise.all(clients.map(c => c.next('time_up')));
  state(a, id, 999, false, 2);
  a.send({ type: 'state', matchId: id, seq: 3, score: 90, hp: 100, finished: true, final: true });
  b.send({ type: 'state', matchId: id, seq: 2, score: 100, hp: 100, finished: true, final: true });
  const result = await a.next('result'); await b.next('result'); assert.deepEqual(result.players.map(p => p.score), [100, 90]);
  await a.next('room', m => !m.started && m.matchId === id); const second = await readyAll(clients); assert.notEqual(second, id);
  timers.jobs.find(j => j.delay === 120000).fn();
  state(a, second, 10, false); assert.equal((await b.next('room', m => m.started && m.matchId === second && m.players.some(p => p.score === 10))).started, true);
});

test('deadline grace falls back to the latest score and validates host duration controls', async t => {
  let clock = Date.now(), tick; const timers = fakeTimers();
  const { base } = await fixture(t, { now: () => clock, after: timers.after, schedule: fn => { tick = fn; return setInterval(() => {}, 2147483647); } });
  const { clients } = await group(base, 2); const [a, b] = clients;
  b.send({ type: 'configure', durationSeconds: 60 }); assert.match((await b.next('error')).message, /房主/);
  a.send({ type: 'configure', durationSeconds: 7 }); assert.match((await a.next('error')).message, /时长/);
  a.send({ type: 'configure', durationSeconds: 60 }); await a.next('room', m => m.durationSeconds === 60);
  const id = await readyAll(clients); state(a, id, 60, false); state(b, id, 80, false); await a.next('room', m => m.players.some(p => p.score === 80));
  clock += 60000; tick(); await a.next('time_up');
  a.send({ type: 'state', matchId: id, seq: 2, score: 90, hp: 100, finished: true, final: true }); await b.next('room', m => m.players.some(p => p.score === 90));
  clock += 1500; timers.jobs.find(j => j.delay === 1500).fn();
  const result = await b.next('result'); assert.deepEqual(result.players.map(p => p.score), [90, 80]);
});

test('friend invitations require membership and ownership and can join without typing a room code', async t => {
  let clock = Date.now(); const { base } = await fixture(t, { now: () => clock });
  const owner = await register(base, '房主'), friend = await register(base, '好友'), outsider = await register(base, '路人');
  await post(base, '/api/friends', { friendCode: friend.friendCode }, owner);
  const a = peer(base), b = peer(base), c = peer(base); await Promise.all([a.next('hello'), b.next('hello'), c.next('hello')]);
  a.send({ type: 'create', name: '房主', token: owner.token, difficulty: 'EASY', maxPlayers: 3 }); const room = await a.next('room');
  assert.equal((await post(base, '/api/invites', { friendId: friend.id, roomCode: room.code })).status, 401);
  assert.equal((await post(base, '/api/invites', { friendId: friend.id, roomCode: room.code }, outsider)).status, 403);
  assert.equal((await post(base, '/api/invites', { friendId: outsider.id, roomCode: room.code }, owner)).status, 403);
  assert.equal((await post(base, '/api/invites', { friendId: friend.id, roomCode: room.code }, owner)).status, 201);
  assert.equal((await post(base, '/api/invites', { friendId: friend.id, roomCode: room.code }, owner)).status, 200);
  const inbox = await query(base, '/api/invites', friend); assert.equal(inbox.invites.length, 1); let invite = inbox.invites[0];
  assert.equal((await query(base, '/api/invites', outsider)).invites.length, 0); assert.equal(invite.token, undefined);
  c.send({ type: 'join', name: '路人', token: outsider.token, code: room.code, inviteId: invite.id }); assert.match((await c.next('error')).message, /不属于/);
  assert.equal((await post(base, '/api/invites/dismiss', { inviteId: invite.id }, outsider)).status, 404);
  assert.equal((await post(base, '/api/invites/dismiss', { inviteId: invite.id }, friend)).status, 200); assert.equal((await query(base, '/api/invites', friend)).invites.length, 0);
  await post(base, '/api/invites', { friendId: friend.id, roomCode: room.code }, owner); invite = (await query(base, '/api/invites', friend)).invites[0];
  b.send({ type: 'join', name: '好友', token: friend.token, code: invite.roomCode, inviteId: invite.id }); assert.equal((await b.next('room')).players.length, 2);
  assert.equal((await query(base, '/api/invites', friend)).invites.length, 0);
  assert.equal((await post(base, '/api/invites', { friendId: friend.id, roomCode: room.code }, owner)).status, 409);
  const replay = peer(base); await replay.next('hello'); replay.send({ type: 'join', name: '好友', token: friend.token, code: room.code, inviteId: invite.id }); assert.match((await replay.next('error')).message, /不存在/);
});

test('invites expire, survive a full-room join failure, and are invalidated when the match starts', async t => {
  let clock = Date.now(); const { base } = await fixture(t, { now: () => clock });
  const owner = await register(base, '房主'), target = await register(base, '好友'); await post(base, '/api/friends', { friendCode: target.friendCode }, owner);
  const a = peer(base), b = peer(base), fill = peer(base); await Promise.all([a.next('hello'), b.next('hello'), fill.next('hello')]);
  a.send({ type: 'create', name: '房主', token: owner.token, difficulty: 'EASY', maxPlayers: 2 }); const room = await a.next('room');
  await post(base, '/api/invites', { friendId: target.id, roomCode: room.code }, owner); let invite = (await query(base, '/api/invites', target)).invites[0];
  clock += 120001; assert.equal((await query(base, '/api/invites', target)).invites.length, 0);
  b.send({ type: 'join', name: '好友', token: target.token, code: room.code, inviteId: invite.id }); assert.match((await b.next('error')).message, /过期/);
  await post(base, '/api/invites', { friendId: target.id, roomCode: room.code }, owner); invite = (await query(base, '/api/invites', target)).invites[0];
  fill.send({ type: 'join', name: '占位', code: room.code }); await fill.next('room');
  b.send({ type: 'join', name: '好友', token: target.token, code: room.code, inviteId: invite.id }); assert.match((await b.next('error')).message, /已满/);
  assert.equal((await query(base, '/api/invites', target)).invites.length, 1);
  fill.send({ type: 'leave' }); await fill.next('aborted'); await a.next('room', m => m.players.length === 1 && m.players[0].name === '房主');
  b.send({ type: 'join', name: '好友', token: target.token, code: room.code, inviteId: invite.id }); await b.next('room');
  const other = await register(base, '另一位'); await post(base, '/api/friends', { friendCode: other.friendCode }, owner);
  a.send({ type: 'configure', maxPlayers: 3 }); await a.next('room', m => m.maxPlayers === 3);
  await post(base, '/api/invites', { friendId: other.id, roomCode: room.code }, owner);
  await readyAll([a, b]); assert.equal((await query(base, '/api/invites', other)).invites.length, 0);
  assert.equal((await post(base, '/api/invites', { friendId: other.id, roomCode: room.code }, owner)).status, 409);
});

test('different multiplayer time limits have separate scoreboards', async t => {
  const { base } = await fixture(t); const player = await register(base);
  for (const seconds of [60, 120]) assert.equal((await post(base, '/api/scores', { id: 'limit-' + seconds, name: player.name, difficulty: 'NORMAL', mode: 'MULTI_TIMED_' + seconds, score: seconds * 10 }, player)).status, 201);
  assert.equal((await query(base, '/api/scores?difficulty=NORMAL&mode=MULTI_TIMED_60', player)).myBest, 600);
  assert.equal((await query(base, '/api/scores?difficulty=NORMAL&mode=MULTI_TIMED_120', player)).myBest, 1200);
  assert.equal((await fetch(base + '/api/scores?difficulty=NORMAL&mode=MULTI_TIMED_7')).status, 400);
});

test('eight players start together, capacity is enforced, and every client receives the complete result', async t => {
  const { base } = await fixture(t); const { clients, code } = await group(base, 8);
  const ninth = peer(base); await ninth.next('hello'); ninth.send({ type: 'join', name: 'P8', code });
  assert.match((await ninth.next('error')).message, /已满/);
  const matchId = await readyAll(clients);
  for (let i = 0; i < 8; i++) state(clients[i], matchId, i * 10);
  const results = await Promise.all(clients.map(c => c.next('result')));
  for (const result of results) {
    assert.equal(result.players.length, 8); assert.equal(result.players[0].score, 70); assert.equal(result.players[0].rank, 1);
    assert.deepEqual(result.players.map(p => p.rank), [1, 2, 3, 4, 5, 6, 7, 8]);
  }
  ninth.send({ type: 'join', name: 'P8', code }); assert.match((await ninth.next('error')).message, /已满/);
});

test('a solo player cannot start and changes to the waiting roster clear readiness', async t => {
  const { base } = await fixture(t); const a = peer(base), b = peer(base);
  await Promise.all([a.next('hello'), b.next('hello')]); a.send({ type: 'create', name: '甲', difficulty: 'EASY' });
  const room = await a.next('room'); a.send({ type: 'ready', ready: true });
  assert.equal((await a.next('room', m => m.players[0].ready)).started, false);
  b.send({ type: 'join', name: '乙', code: room.code });
  const changed = await b.next('room'); assert.ok(changed.players.every(p => !p.ready));
  b.send({ type: 'ready', ready: true }); assert.equal((await b.next('room', m => m.players.some(p => p.ready))).started, false);
  a.send({ type: 'ready', ready: true }); await a.next('room', m => m.players.every(p => p.ready)); a.send({ type: 'start' }); await Promise.all([a.next('start'), b.next('start')]);
});

test('active departure is a forfeit, does not stop peers, and cannot contaminate a different room', async t => {
  const { base } = await fixture(t); const { clients, ids } = await group(base, 3); const [a, b, c] = clients;
  const matchId = await readyAll(clients); state(a, matchId, 999, false);
  await b.next('room', m => m.players.some(p => p.score === 999));
  a.send({ type: 'leave' }); await a.next('aborted');
  const changed = await b.next('room', m => m.players.some(p => p.forfeited));
  assert.equal(changed.players.find(p => p.id === ids[0]).rank, null);
  a.send({ type: 'create', name: '新房', difficulty: 'EASY' }); assert.match((await a.next('error')).message, /重新连接/);
  state(b, matchId, 100); state(c, matchId, 200);
  const result = await b.next('result'); await c.next('result');
  assert.deepEqual(result.players.map(p => p.id), [ids[2], ids[1], ids[0]]);
  assert.deepEqual(result.players.map(p => p.rank), [1, 2, null]);
});

test('finished players retain their score after disconnect and equal scores share the first place', async t => {
  const { base } = await fixture(t); const { clients, ids } = await group(base, 3); const [a, b, c] = clients;
  const matchId = await readyAll(clients); state(a, matchId, 300);
  await b.next('room', m => m.players.some(p => p.id === ids[0] && p.finished)); a.ws.close();
  const changed = await b.next('room', m => m.players.some(p => p.id === ids[0] && !p.connected));
  assert.equal(changed.players.find(p => p.id === ids[0]).forfeited, false);
  state(b, matchId, 300); state(c, matchId, 100);
  const result = await b.next('result'); await c.next('result');
  assert.deepEqual(result.players.map(p => p.rank), [1, 1, 3]); assert.equal(result.players[0].id, ids[0]);
});

test('state timeout removes only the stale player and remaining players can finish normally', async t => {
  let tick, time = Date.now();
  const { base } = await fixture(t, { now: () => time, schedule: fn => { tick = fn; return setInterval(() => {}, 2147483647); } });
  const { clients, ids } = await group(base, 3); const [a, b, c] = clients; const matchId = await readyAll(clients);
  time += 31000; state(b, matchId, 10, false); state(c, matchId, 20, false);
  a.send({ type: 'ready', ready: true }); await a.next('error');
  await b.next('room', m => m.players.some(p => p.score === 20)); tick();
  await a.next('aborted'); const changed = await b.next('room', m => m.players.some(p => p.forfeited));
  assert.equal(changed.players.find(p => p.id === ids[0]).forfeited, true); assert.equal(changed.players.filter(p => !p.finished).length, 2);
  state(b, matchId, 100, true, 2); state(c, matchId, 200, true, 2);
  const result = await b.next('result'); await c.next('result'); assert.deepEqual(result.players.map(p => p.rank), [1, 2, null]);
});

test('global match and waiting-room time limits close every affected room', async t => {
  let tick, time = Date.now();
  const { base } = await fixture(t, { now: () => time, schedule: fn => { tick = fn; return setInterval(() => {}, 2147483647); } });
  const { clients } = await group(base, 2); await readyAll(clients);
  const waiting = peer(base); await waiting.next('hello'); waiting.send({ type: 'create', name: '等候', difficulty: 'EASY' }); await waiting.next('room');
  time += 31 * 60000; tick(); await Promise.all([...clients, waiting].map(c => c.next('aborted')));
});

test('only the host can configure/start/kick and ready players cannot be kicked', async t => {
  const { base } = await fixture(t); const { clients, ids, code } = await group(base, 3); const [a, b, c] = clients;
  b.send({ type: 'start' }); assert.match((await b.next('error')).message, /房主/);
  a.send({ type: 'start' }); assert.match((await a.next('error')).message, /全员准备/);
  b.send({ type: 'configure', maxPlayers: 3 }); assert.match((await b.next('error')).message, /房主/);
  a.send({ type: 'configure', maxPlayers: 2 }); assert.match((await a.next('error')).message, /当前人数/);
  a.send({ type: 'configure', maxPlayers: 3 }); assert.equal((await a.next('room', m => m.maxPlayers === 3)).players.length, 3);
  const d = peer(base); await d.next('hello'); d.send({ type: 'join', name: '新玩家', code }); assert.match((await d.next('error')).message, /已满/);
  b.send({ type: 'ready', ready: true }); await a.next('room', m => m.players.some(p => p.id === ids[1] && p.ready));
  a.send({ type: 'kick', playerId: ids[1] }); assert.match((await a.next('error')).message, /未准备/);
  c.send({ type: 'kick', playerId: ids[1] }); assert.match((await c.next('error')).message, /房主/);
  b.send({ type: 'ready', ready: false }); await a.next('room', m => m.players.every(p => !p.ready));
  a.send({ type: 'kick', playerId: ids[1] }); await b.next('kicked');
  await a.next('room', m => m.players.length === 2);
  d.send({ type: 'join', name: '新玩家', code }); assert.equal((await d.next('room')).players.length, 3);
});

test('host transfer and rematch preserve the room but reject all previous-round state', async t => {
  const { base } = await fixture(t); const { clients, ids, code } = await group(base, 3); const [a, b, c] = clients;
  a.ws.close(); const waiting = await b.next('room', m => m.players.length === 2); assert.equal(waiting.hostId, ids[1]);
  b.send({ type: 'configure', maxPlayers: 2 }); await b.next('room', m => m.maxPlayers === 2);
  const first = await readyAll([b, c]); state(b, first, 100); state(c, first, 200);
  await Promise.all([b.next('result'), c.next('result')]);
  const again = await b.next('room', m => !m.started && m.matchId === first); assert.equal(again.code, code); assert.ok(again.players.every(p => !p.ready && p.score === 0));
  const second = await readyAll([b, c]); assert.notEqual(first, second);
  state(b, first, 999, true, 99); state(c, second, 50);
  const current = await c.next('room', m => m.matchId === second && m.players.some(p => p.score === 50)); assert.equal(current.players.find(p => p.id === ids[1]).score, 0);
  state(b, second, 20); const result = await b.next('result'); await c.next('result'); assert.deepEqual(result.players.map(p => p.score), [50, 20]);
});

test('all-ready rooms wait for the host and room controls are unavailable during combat', async t => {
  const { base } = await fixture(t); const { clients, ids } = await group(base, 2); const [a, b] = clients;
  clients.forEach(c => c.send({ type: 'ready', ready: true })); await a.next('room', m => m.players.every(p => p.ready));
  a.send({ type: 'configure', maxPlayers: 3 }); const changed = await a.next('room', m => m.maxPlayers === 3);
  assert.equal(changed.started, false); assert.ok(changed.players.every(p => !p.ready));
  await readyAll(clients);
  a.send({ type: 'kick', playerId: ids[1] }); assert.match((await a.next('error')).message, /等候房间/);
  a.send({ type: 'configure', maxPlayers: 2 }); assert.match((await a.next('error')).message, /等候房间/);
});

test('campaign stages have independent online leaderboards', async t => {
  const { base } = await fixture(t); const player = await register(base);
  for (const [stage, score] of [[1, 500], [2, 900]]) {
    assert.equal((await post(base, '/api/scores', { id: 'stage-' + stage, name: player.name, difficulty: 'NORMAL', mode: 'CAMPAIGN_' + stage, score }, player)).status, 201);
  }
  assert.equal((await query(base, '/api/scores?difficulty=NORMAL&mode=CAMPAIGN_1', player)).myBest, 500);
  assert.equal((await query(base, '/api/scores?difficulty=NORMAL&mode=CAMPAIGN_2', player)).myBest, 900);
  assert.equal((await query(base, '/api/scores?difficulty=NORMAL&mode=CAMPAIGN_3', player)).records.length, 0);
  assert.equal((await fetch(base + '/api/scores?difficulty=NORMAL&mode=CAMPAIGN_6')).status, 400);
});

test('a timeout settling the round must not remove completed players from the rematch lobby', async t => {
  let tick, time = Date.now();
  const { base } = await fixture(t, { now: () => time, schedule: fn => { tick = fn; return setInterval(() => {}, 2147483647); } });
  const { clients, ids } = await group(base, 2); const [a, b] = clients; const matchId = await readyAll(clients);
  state(b, matchId, 200); await a.next('room', m => m.players.some(p => p.id === ids[1] && p.finished));
  time += 31000; tick(); await b.next('result');
  const waiting = await b.next('room', m => !m.started && m.matchId === matchId); assert.equal(waiting.hostId, ids[1]);
  b.send({ type: 'configure', maxPlayers: 2 }); assert.equal((await b.next('room', m => !m.started && m.maxPlayers === 2)).players.length, 1);
});
test('an oversized JSON request receives an error and the service stays usable', async t => {
  const { base } = await fixture(t);
  const response = await post(base, '/api/players', { name: 'x'.repeat(8192) });
  assert.equal(response.status, 413);
  assert.equal((await response.json()).error, '请求内容过大');
  assert.equal((await register(base)).name, '测试飞行员');
});

test('leaderboard validation, idempotency, sorting and persistent reload', async t => {
  const { base, dataDir } = await fixture(t);
  const player = await register(base);
  const submit = r => post(base, '/api/scores', r, player);
  const record = { id: 'game-1', playerId: player.id, name: '测试飞行员', difficulty: 'NORMAL', score: 100 };
  assert.equal((await submit(record)).status, 201);
  assert.equal((await submit(record)).status, 200);
  assert.equal((await submit({ ...record, score: 999 })).status, 409);
  assert.equal((await submit({ ...record, id: 'bad', score: -1 })).status, 400);
  assert.equal((await submit(null)).status, 400);
  assert.equal((await submit({ ...record, id: 'game-2', score: 300 })).status, 201);
  const rows = (await (await fetch(base + '/api/scores?difficulty=NORMAL')).json()).records;
  assert.deepEqual(rows.map(x => x.score), [300]);
  const second = createService({ dataDir });
  const address = await second.listen(0, '127.0.0.1');
  try { assert.equal((await (await fetch(`http://127.0.0.1:${address.port}/api/scores?difficulty=NORMAL`)).json()).records.length, 1); }
  finally { await second.close(); }
});
test('two-player ready/start, stale state rejection, final score and room cleanup', async t => {
  const { base } = await fixture(t); const a = peer(base), b = peer(base), c = peer(base);
  const [ha] = await Promise.all([a.next('hello'), b.next('hello'), c.next('hello')]);
  a.send({ type: 'create', name: '甲', difficulty: 'HARD' }); const room = await a.next('room');
  b.send({ type: 'join', name: '乙', code: room.code }); await b.next('room'); await a.next('room');
  a.send({ type: 'ready', ready: true }); await a.next('room'); await b.next('room');
  b.send({ type: 'ready', ready: true }); await a.next('room'); await b.next('room');
  a.send({ type: 'start' });
  const [start, other] = await Promise.all([a.next('start'), b.next('start')]); assert.equal(start.matchId, other.matchId);
  c.send({ type: 'join', name: '丙', code: room.code }); assert.match((await c.next('error')).message, /已开始/);
  a.send({ type: 'state', matchId: start.matchId, seq: 2, score: 100, hp: 80, finished: false });
  await a.next('room', m => m.players.some(p => p.score === 100)); await b.next('room', m => m.players.some(p => p.score === 100));
  a.send({ type: 'state', matchId: start.matchId, seq: 1, score: 500, hp: 100, finished: false });
  b.send({ type: 'state', matchId: start.matchId, seq: 1, score: 50, hp: 0, finished: true });
  const state = await a.next('room', m => m.players.some(p => p.score === 50)); await b.next('room', m => m.players.some(p => p.score === 50)); assert.equal(state.players.find(p => p.id === ha.id).score, 100);
  a.send({ type: 'state', matchId: start.matchId, seq: 3, score: 120, hp: 0, finished: true });
  const result = await a.next('result'); await b.next('result'); assert.deepEqual(result.players.map(p => p.score), [120, 50]);
  c.send({ type: 'join', name: '丙', code: room.code }); assert.equal((await c.next('room')).players.length, 3);
});
test('departure in a waiting room preserves remaining players and permits replacements', async t => {
  const { base } = await fixture(t); const a = peer(base), b = peer(base);
  await Promise.all([a.next('hello'), b.next('hello')]);
  a.send({ type: 'create', name: '甲', difficulty: 'EASY' }); const room = await a.next('room');
  b.send({ type: 'join', name: '乙', code: room.code }); await b.next('room'); a.ws.close();
  const remaining = await b.next('room', m => m.players.length === 1);
  assert.equal(remaining.players[0].name, '乙'); assert.equal(remaining.players[0].ready, false);
  const c = peer(base); await c.next('hello'); c.send({ type: 'join', name: '丙', code: room.code });
  assert.equal((await c.next('room')).players.length, 2);
});

test('authenticated identities, friend scope, personal ranks and independent challenge boards', async t => {
  const { base, dataDir } = await fixture(t);
  const a = await register(base, '甲'), b = await register(base, '乙'), c = await register(base, '丙');
  assert.match(a.friendCode, /^\d{8}$/); assert.notEqual(a.friendCode, b.friendCode);
  assert.equal((await fetch(base + '/api/friends')).status, 401);
  assert.equal((await post(base, '/api/friends', { friendCode: a.friendCode }, a)).status, 400);
  assert.equal((await post(base, '/api/friends', { friendCode: '00000000' }, a)).status, 404);
  assert.equal((await post(base, '/api/friends', { friendCode: b.friendCode }, a)).status, 200);
  assert.equal((await post(base, '/api/friends', { friendCode: b.friendCode }, a)).status, 200);
  const friends = await query(base, '/api/friends', a); assert.equal(friends.friends.length, 1);
  assert.equal(friends.friends[0].id, b.id); assert.equal(friends.friends[0].token, undefined);
  for (const [p, score] of [[a, 300], [b, 400], [c, 900]]) {
    assert.equal((await post(base, '/api/scores', { id: p.id, name: p.name, difficulty: 'NORMAL', mode: 'TIMED', score }, p)).status, 201);
  }
  assert.equal((await post(base, '/api/scores', { id: 'forged', playerId: b.id, name: '伪造', difficulty: 'NORMAL', score: 50 }, a)).status, 403);
  assert.equal((await post(base, '/api/scores', { id: 'anonymous', name: '游客', difficulty: 'NORMAL', score: 50 })).status, 401);
  const all = await query(base, '/api/scores?difficulty=NORMAL&mode=TIMED', a);
  assert.equal(all.myRank, 3); assert.equal(all.myBest, 300); assert.equal(all.totalPlayers, 3);
  const restricted = await query(base, '/api/scores?difficulty=NORMAL&mode=TIMED&scope=friends', a);
  assert.deepEqual(restricted.records.map(r => r.playerId), [b.id, a.id]); assert.equal(restricted.myRank, 2);
  assert.equal((await query(base, '/api/scores?difficulty=NORMAL&mode=BOSS_RUSH', a)).records.length, 0);
  assert.equal((await fetch(base + '/api/scores?difficulty=NORMAL&mode=TIMED&scope=friends')).status, 401);
  assert.equal((await fetch(base + '/api/scores?difficulty=NORMAL&mode=UNKNOWN')).status, 400);
  assert.equal(readFileSync(path.join(dataDir, 'service.json'), 'utf8').includes(a.token), false);
  const second = createService({ dataDir }); const address = await second.listen(0, '127.0.0.1');
  try { assert.equal((await query(`http://127.0.0.1:${address.port}`, '/api/friends', a)).friends.length, 1); }
  finally { await second.close(); }
  assert.equal((await post(base, '/api/friends/remove', { friendCode: b.friendCode }, a)).status, 200);
  assert.equal((await query(base, '/api/friends', a)).friends.length, 0);
  await Promise.all([post(base, '/api/friends', { friendCode: b.friendCode }, a), post(base, '/api/friends', { friendCode: c.friendCode }, a)]);
  assert.equal((await query(base, '/api/friends', a)).friends.length, 2);
});

test('weekly boundary is Monday in Shanghai and cannot be forged by client timestamps', async t => {
  let time = Date.parse('2026-11-08T15:59:59Z');
  const { base } = await fixture(t, { now: () => time }); const player = await register(base);
  const record = { id: 'old-week', name: player.name, difficulty: 'EASY', mode: 'NO_PROPS', score: 900, time: '2099-01-01T00:00:00Z' };
  await post(base, '/api/scores', record, player);
  time += 2000;
  await post(base, '/api/scores', { ...record, id: 'new-week', score: 600, time: '2000-01-01T00:00:00Z' }, player);
  const week = await query(base, '/api/scores?difficulty=EASY&mode=NO_PROPS&period=week', player);
  assert.equal(week.weekStart, '2026-11-08T16:00:00.000Z'); assert.equal(week.myBest, 600);
  assert.equal((await query(base, '/api/scores?difficulty=EASY&mode=NO_PROPS', player)).myBest, 900);
  assert.equal(weekStart(time), Date.parse('2026-11-08T16:00:00Z'));
});

test('personal rank remains correct beyond first 100 and legacy score data is retained', async t => {
  const now = Date.parse('2026-11-11T00:00:00Z');
  const rows = Array.from({ length: 105 }, (_, i) => ({ id: 'game-' + i, playerId: 'player-' + i, name: 'p', difficulty: 'EASY', mode: 'SOLO', score: 105 - i, time: new Date(now).toISOString() }));
  const board = leaderboard(rows, { difficulty: 'EASY', mode: 'STANDARD', period: 'all', scope: 'all', player: { id: 'player-104', friends: [] }, now });
  assert.equal(board.records.length, 100); assert.equal(board.myRank, 105);
  const dataDir = mkdtempSync(path.join(tmpdir(), 'aircraftwar-test-'));
  writeFileSync(path.join(dataDir, 'scores.json'), JSON.stringify(rows));
  const service = createService({ dataDir }); const address = await service.listen(0, '127.0.0.1');
  t.after(async () => { await service.close(); removeTemp(dataDir); });
  const base = `http://127.0.0.1:${address.port}`;
  await register(base);
  assert.equal((await query(base, '/api/scores?difficulty=EASY&mode=STANDARD')).totalPlayers, 105);
  assert.equal(JSON.parse(readFileSync(path.join(dataDir, 'scores.json'), 'utf8')).length, 105);
});
