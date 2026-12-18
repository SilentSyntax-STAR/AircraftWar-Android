import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { randomUUID, randomInt, randomBytes, createHash } from 'node:crypto';
import { WebSocketServer, WebSocket } from 'ws';
import { canonicalMode, validMode, leaderboard } from './boards.mjs';
import { MAX_PLAYERS, MIN_PLAYERS, rankPlayers } from './matches.mjs';

const difficulties = new Set(['EASY', 'NORMAL', 'HARD']);
const validId = x => typeof x === 'string' && /^[a-zA-Z0-9-]{1,64}$/.test(x);
const validName = x => typeof x === 'string' && x.trim().length > 0 && x.length <= 20 && !/[\x00-\x1f]/.test(x);
const validScore = x => Number.isSafeInteger(x) && x >= 0 && x <= 10000000;
const durations = new Set([0, 60, 120, 180, 300]);
const MAX_REQUEST_BYTES = 8192;
const FINAL_STATE_GRACE_MS = 1500;

/** Classroom service. All scores are client-reported; validation is not anti-cheat. */
export function createService({ dataDir = path.join(path.dirname(fileURLToPath(import.meta.url)), 'data'), now = Date.now, schedule = setInterval, after = setTimeout } = {}) {
  fs.mkdirSync(dataDir, { recursive: true });
  const scoreFile = path.join(dataDir, 'scores.json');
  const databaseFile = path.join(dataDir, 'service.json');
  // Fail visibly instead of replacing corrupt storage with an empty leaderboard.
  let database = fs.existsSync(databaseFile) ? JSON.parse(fs.readFileSync(databaseFile, 'utf8')) : {
    records: fs.existsSync(scoreFile) ? JSON.parse(fs.readFileSync(scoreFile, 'utf8')) : [], players: []
  };
  if (!Array.isArray(database.records) || !Array.isArray(database.players)) throw new Error('Invalid leaderboard storage; original file preserved');
  const digest = value => createHash('sha256').update(value).digest('hex');
  const publicPlayer = p => ({ id: p.id, name: p.name, friendCode: p.friendCode });
  function save(next) {
    fs.writeFileSync(databaseFile + '.tmp', JSON.stringify(next), 'utf8'); fs.renameSync(databaseFile + '.tmp', databaseFile); database = next;
  }
  function authenticated(req) {
    const token = req.headers.authorization?.match(/^Bearer ([a-f0-9]{64})$/)?.[1];
    return identityFromToken(token);
  }
  function identityFromToken(token) { return typeof token === 'string' && /^[a-f0-9]{64}$/.test(token) ? database.players.find(p => p.tokenHash === digest(token)) : null; }
  async function readJson(req) {
    let size = 0; const chunks = [];
    // Keep the socket open long enough to send a 413 response.
    for await (const chunk of req.iterator({ destroyOnReturn: false })) {
      size += chunk.length;
      if (size > MAX_REQUEST_BYTES) throw Object.assign(new Error('请求内容过大'), { status: 413 });
      chunks.push(chunk);
    }
    try { const r = JSON.parse(Buffer.concat(chunks).toString('utf8')); if (!r || typeof r !== 'object' || Array.isArray(r)) throw new Error(); return r; }
    catch { throw Object.assign(new Error('JSON格式错误'), { status: 400 }); }
  }
  const rooms = new Map(), rates = new Map(), invites = new Map();
  function pruneInvites() { for (const [id, invite] of invites) { const room = rooms.get(invite.roomCode); if (invite.expiresAt <= now() || !room || room.started) invites.delete(id); } }
  function limited(key, limit, window = 60000) {
    const t = now(), old = rates.get(key);
    const entry = !old || old.until <= t ? { count: 0, until: t + window } : old;
    entry.count++; rates.set(key, entry); return entry.count > limit;
  }
  function json(res, status, body) {
    res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store' }); res.end(JSON.stringify(body));
  }
  const server = http.createServer(async (req, res) => {
    try {
      const url = new URL(req.url, 'http://localhost');
      if (req.method === 'GET' && url.pathname === '/health') return json(res, 200, { ok: true });
      if (req.method === 'POST' && url.pathname === '/api/players') {
        if (limited('register:' + req.socket.remoteAddress, 30)) return json(res, 429, { error: '创建身份过于频繁' });
        const body = await readJson(req);
        if (!validName(body.name)) return json(res, 400, { error: '昵称需为1至20个字符' });
        if (database.players.length >= 10000) return json(res, 507, { error: '玩家容量已满' });
        const token = randomBytes(32).toString('hex');
        let friendCode; do { friendCode = String(randomInt(10000000, 100000000)); } while (database.players.some(p => p.friendCode === friendCode));
        const player = { id: randomUUID(), name: body.name.trim(), friendCode, tokenHash: digest(token), friends: [] };
        save({ ...database, players: [...database.players, player] }); return json(res, 201, { ...publicPlayer(player), token });
      }
      const me = authenticated(req);
      if (url.pathname === '/api/invites' || url.pathname === '/api/invites/dismiss') {
        if (!me) return json(res, 401, { error: '请先连接玩家身份' });
        pruneInvites();
        if (req.method === 'GET' && url.pathname === '/api/invites') return json(res, 200, { invites: [...invites.values()].filter(i => i.recipientId === me.id).map(i => ({ id: i.id, senderName: i.senderName, roomCode: i.roomCode, expiresAt: i.expiresAt })) });
        if (req.method === 'POST' && url.pathname === '/api/invites/dismiss') {
          const body = await readJson(req), invite = invites.get(body.inviteId);
          if (!invite || invite.recipientId !== me.id) return json(res, 404, { error: '邀请不存在或已失效' });
          invites.delete(invite.id); return json(res, 200, { ok: true });
        }
        if (req.method === 'POST' && url.pathname === '/api/invites') {
          const body = await readJson(req), room = rooms.get(body.roomCode);
          if (!room || room.started || room.players.length >= room.maxPlayers) return json(res, 409, { error: '房间已满、已开始或已关闭' });
          if (!room.players.some(p => p.connected && p.accountId === me.id)) return json(res, 403, { error: '只能邀请好友进入自己所在的房间' });
          const currentMe = database.players.find(p => p.id === me.id);
          if (!currentMe.friends.includes(body.friendId)) return json(res, 403, { error: '只能邀请已关注的好友' });
          const friend = database.players.find(p => p.id === body.friendId);
          if (!friend || friend.id === me.id) return json(res, 400, { error: '好友无效' });
          if (room.players.some(p => p.connected && p.accountId === friend.id)) return json(res, 409, { error: '好友已经在当前房间' });
          const existing = [...invites.values()].find(i => i.senderId === me.id && i.recipientId === friend.id && i.roomCode === room.code);
          if (existing) return json(res, 200, { ok: true });
          if (limited('invite:' + me.id, 20) || invites.size >= 1000) return json(res, 429, { error: '邀请过于频繁，请稍后再试' });
          const invite = { id: randomUUID(), senderId: me.id, senderName: me.name, recipientId: friend.id, roomCode: room.code, expiresAt: now() + 120000 };
          invites.set(invite.id, invite); return json(res, 201, { ok: true });
        }
      }
      if (url.pathname === '/api/me' || url.pathname === '/api/friends' || url.pathname === '/api/friends/remove') {
        if (!me) return json(res, 401, { error: '玩家身份失效，请在好友页面重新连接' });
        if (req.method === 'GET' && url.pathname === '/api/me') return json(res, 200, publicPlayer(me));
        if (req.method === 'GET' && url.pathname === '/api/friends') return json(res, 200, { friends: database.players.filter(p => me.friends.includes(p.id)).map(publicPlayer) });
        if (req.method === 'POST' && url.pathname !== '/api/me') {
          const body = await readJson(req), friend = database.players.find(p => p.friendCode === body.friendCode);
          const currentMe = database.players.find(p => p.id === me.id);
          if (!friend) return json(res, 404, { error: '未找到此玩家编号' });
          if (friend.id === me.id) return json(res, 400, { error: '不能添加自己' });
          const removing = url.pathname.endsWith('/remove');
          if (!removing && currentMe.friends.length >= 100 && !currentMe.friends.includes(friend.id)) return json(res, 400, { error: '最多关注100位好友' });
          const friends = removing ? currentMe.friends.filter(id => id !== friend.id) : [...new Set([...currentMe.friends, friend.id])];
          save({ ...database, players: database.players.map(p => p.id === me.id ? { ...p, friends } : p) });
          return json(res, 200, { ok: true });
        }
      }
      if (req.method === 'GET' && url.pathname === '/api/scores') {
        if (!difficulties.has(url.searchParams.get('difficulty'))) return json(res, 400, { error: '无效难度' });
        const mode = canonicalMode(url.searchParams.get('mode')), period = url.searchParams.get('period') || 'all', scope = url.searchParams.get('scope') || 'all';
        if (!validMode(mode) || !['week', 'all'].includes(period) || !['friends', 'all'].includes(scope)) return json(res, 400, { error: '榜单筛选条件无效' });
        if ((scope === 'friends' || req.headers.authorization) && !me) return json(res, 401, { error: '玩家身份失效，请重新连接' });
        return json(res, 200, leaderboard(database.records, { difficulty: url.searchParams.get('difficulty'), mode, period, scope, player: me, now: now() }));
      }
      if (req.method === 'POST' && url.pathname === '/api/scores') {
        if (!me) return json(res, 401, { error: '请先连接玩家身份' });
        if (limited('http:' + req.socket.remoteAddress, 60)) return json(res, 429, { error: '提交过于频繁，请稍后重试' });
        const r = await readJson(req); r.mode = canonicalMode(r.mode);
        if (!validId(r.id) || !validName(r.name) || !difficulties.has(r.difficulty) || !validScore(r.score) || !validMode(r.mode))
          return json(res, 400, { error: '成绩字段不完整或数值不合法' });
        if (r.playerId && r.playerId !== me.id) return json(res, 403, { error: '不能以其他玩家的身份提交成绩' });
        r.name = r.name.trim(); r.playerId = me.id;
        const existing = database.records.find(x => x.id === r.id);
        if (existing) {
          const same = ['playerId', 'name', 'difficulty', 'score'].every(k => existing[k] === r[k]) && canonicalMode(existing.mode) === r.mode;
          return json(res, same ? 200 : 409, same ? { ok: true, duplicate: true } : { error: '同一局编号不能提交不同成绩' });
        }
        if (database.records.length >= 10000) return json(res, 507, { error: '服务器成绩容量已满，请联系管理员' });
        const next = [...database.records, { id: r.id, playerId: me.id, name: r.name, difficulty: r.difficulty, mode: r.mode, score: r.score, time: new Date(now()).toISOString() }];
        save({ ...database, records: next, players: database.players.map(p => p.id === me.id ? { ...p, name: r.name } : p) });
        return json(res, 201, { ok: true });
      }
      json(res, 404, { error: '接口不存在' });
    } catch (e) {
      if (res.headersSent) { res.end(); return; }
      if (e.status === 413) res.setHeader('Connection', 'close');
      json(res, e.status || 500, { error: e.status ? e.message : '服务器存储或请求处理失败' });
    }
  });
  server.requestTimeout = 15000; server.headersTimeout = 10000;
  const wss = new WebSocketServer({ noServer: true, maxPayload: MAX_REQUEST_BYTES, perMessageDeflate: false });
  function send(ws, data) {
    if (ws.readyState !== WebSocket.OPEN) return;
    if (ws.bufferedAmount >= 65536) { ws.terminate(); return; }
    ws.send(JSON.stringify(data));
  }
  const error = (ws, message) => send(ws, { type: 'error', message });
  const snapshot = room => ({ type: 'room', code: room.code, hostId: room.hostId, matchId: room.matchId, started: room.started, serverNow: now(), durationSeconds: room.durationSeconds, endsAt: room.endsAt, difficulty: room.difficulty, maxPlayers: room.maxPlayers, minPlayers: MIN_PLAYERS, players: rankPlayers(room.players) });
  const broadcast = (room, msg) => room.players.forEach(p => { if (p.connected) send(p.ws, msg); });
  function cancelTimers(room) { clearTimeout(room.endTimer); clearTimeout(room.graceTimer); room.endTimer = null; room.graceTimer = null; }
  function abortRoom(room, message) {
    cancelTimers(room);
    rooms.delete(room.code);
    for (const p of room.players) { p.room = null; send(p.ws, { type: 'aborted', message }); }
  }
  function settle(room) {
    if (!room.players.some(p => p.connected)) { cancelTimers(room); rooms.delete(room.code); return; }
    if (room.durationSeconds > 0 && now() < room.endsAt) return;
    if (room.started && room.players.every(p => p.finished)) {
      cancelTimers(room);
      broadcast(room, { type: 'result', matchId: room.matchId, durationSeconds: room.durationSeconds, reason: room.durationSeconds > 0 ? 'TIME_LIMIT' : 'FINISHED', players: rankPlayers(room.players) });
      room.players = room.players.filter(p => p.connected);
      room.started = false; room.created = now(); room.endsAt = 0; room.finalStateUntil = 0;
      if (!room.players.some(p => p.id === room.hostId)) room.hostId = room.players[0].id;
      room.players.forEach(p => Object.assign(p, { ready: false, score: 0, hp: 100, finished: false, forfeited: false, seq: 0, retired: false }));
      broadcast(room, snapshot(room));
    }
  }
  function timeUp(room, matchId) {
    const time = now();
    if (!room.started || room.matchId !== matchId || room.finalStateUntil || time < room.endsAt) return;
    room.finalStateUntil = time + FINAL_STATE_GRACE_MS;
    broadcast(room, { type: 'time_up', matchId, endsAt: room.endsAt, serverNow: time });
    room.graceTimer = after(() => {
      if (!room.started || room.matchId !== matchId) return;
      room.players.forEach(p => { p.finished = true; }); settle(room);
    }, FINAL_STATE_GRACE_MS); room.graceTimer.unref?.();
    settle(room);
  }
  function leave(player, message = '已退出房间') {
    const room = rooms.get(player.room);
    if (!room) return;
    player.room = null; player.connected = false;
    send(player.ws, { type: 'aborted', message });
    if (!room.started) {
      room.players = room.players.filter(p => p !== player);
      room.players.forEach(p => { p.ready = false; });
      if (room.players.length === 0) rooms.delete(room.code);
      else { if (room.hostId === player.id) room.hostId = room.players[0].id; broadcast(room, snapshot(room)); }
      return;
    }
    // A player who already finished keeps their valid score; an active departure is a forfeit.
    player.retired = true; // The old round retains this entry; use a fresh connection for a different room.
    if (!player.finished) { player.finished = true; player.forfeited = true; }
    if (room.hostId === player.id) room.hostId = room.players.find(p => p.connected)?.id ?? null;
    broadcast(room, { type: 'notice', message: player.name + (player.forfeited ? ' 已退出或掉线，按弃权处理；其余玩家继续' : ' 已离线，已完成成绩保留') });
    broadcast(room, snapshot(room)); settle(room);
  }
  server.on('upgrade', (req, socket, head) => {
    if (req.url !== '/ws' || wss.clients.size >= 100 || limited('connect:' + req.socket.remoteAddress, 60)) { socket.destroy(); return; }
    wss.handleUpgrade(req, socket, head, ws => wss.emit('connection', ws));
  });
  wss.on('connection', ws => {
    const player = { ws, id: randomUUID(), name: '', ready: false, score: 0, hp: 100, finished: false, connected: true, forfeited: false, seq: 0, room: null, seen: now(), rateTime: now(), rateCount: 0 };
    ws.alive = true; send(ws, { type: 'hello', id: player.id });
    ws.on('pong', () => { ws.alive = true; });
    ws.on('error', () => {});
    ws.on('close', () => leave(player));
    ws.on('message', (bytes, binary) => {
      try {
        const t = now();
        if (t - player.rateTime >= 1000) { player.rateTime = t; player.rateCount = 0; }
        if (++player.rateCount > 30 || binary) { ws.close(1008, 'Invalid message rate/type'); return; }
        const m = JSON.parse(bytes.toString()); if (!m || typeof m !== 'object') return error(ws, '消息格式错误');
        if (m.type === 'create' || m.type === 'join') {
          if (player.retired) return error(ws, '本连接已退出对局，请重新连接后再加入房间');
          if (player.room) return error(ws, '已经加入房间');
          if (!validName(m.name)) return error(ws, '昵称需为1至20个字符');
          const account = identityFromToken(m.token);
          if (m.token !== undefined && !account) return error(ws, '玩家身份失效，请重新连接身份');
          let invite;
          let room;
          if (m.type === 'create') {
            if (!difficulties.has(m.difficulty)) return error(ws, '难度无效');
            if (m.maxPlayers !== undefined && (!Number.isInteger(m.maxPlayers) || m.maxPlayers < MIN_PLAYERS || m.maxPlayers > MAX_PLAYERS)) return error(ws, '人数上限必须为2至8人');
            if (m.durationSeconds !== undefined && !durations.has(m.durationSeconds)) return error(ws, '时长只能为不限时或1、2、3、5分钟');
            let code; do { code = String(randomInt(100000, 1000000)); } while (rooms.has(code));
            room = { code, difficulty: m.difficulty, durationSeconds: m.durationSeconds ?? 0, endsAt: 0, finalStateUntil: 0, maxPlayers: m.maxPlayers ?? MAX_PLAYERS, hostId: player.id, players: [], started: false, created: t, startedAt: 0, matchId: null };
            rooms.set(code, room);
          } else {
            if (m.inviteId) {
              pruneInvites(); invite = invites.get(m.inviteId);
              if (!account || !invite || invite.recipientId !== account.id || invite.roomCode !== m.code) return error(ws, '邀请不存在、已过期或不属于当前玩家');
            }
            room = rooms.get(m.code);
            if (!room || room.players.length >= room.maxPlayers || room.started) return error(ws, '房间不存在、已满或已开始');
          }
          Object.assign(player, { name: m.name.trim(), accountId: account?.id ?? null, room: room.code, ready: false, score: 0, hp: 100, finished: false, connected: true, forfeited: false, seq: 0 });
          if (invite) invites.delete(invite.id);
          room.players.forEach(p => { p.ready = false; });
          room.players.push(player); broadcast(room, snapshot(room)); return;
        }
        const room = rooms.get(player.room); if (!room) return error(ws, '请先加入房间');
        if (m.type === 'ready') {
          if (room.started || typeof m.ready !== 'boolean') return error(ws, '当前无法修改准备状态');
          player.ready = m.ready; broadcast(room, snapshot(room));
        } else if (m.type === 'start') {
          if (room.started || room.hostId !== player.id) return error(ws, '只有等候房间的房主可以开局');
          if (room.players.length < MIN_PLAYERS || !room.players.every(p => p.ready)) return error(ws, '至少2人且全员准备后才能开局');
          room.started = true; room.matchId = randomUUID(); room.startedAt = t; room.endsAt = room.durationSeconds > 0 ? t + room.durationSeconds * 1000 : 0;
          room.players.forEach(p => { p.seen = t; p.seq = 0; });
          broadcast(room, { type: 'start', matchId: room.matchId, difficulty: room.difficulty, durationSeconds: room.durationSeconds, endsAt: room.endsAt, serverNow: t }); broadcast(room, snapshot(room));
          if (room.durationSeconds > 0) {
            const id = room.matchId; room.endTimer = after(() => timeUp(room, id), room.durationSeconds * 1000); room.endTimer.unref?.();
          }
          pruneInvites();
        } else if (m.type === 'configure') {
          if (room.started || room.hostId !== player.id) return error(ws, '只有等候房间的房主可以设置人数');
          const maximum = m.maxPlayers ?? room.maxPlayers, duration = m.durationSeconds ?? room.durationSeconds;
          if (!Number.isInteger(maximum) || maximum < MIN_PLAYERS || maximum > MAX_PLAYERS || maximum < room.players.length) return error(ws, '人数上限需为2至8人，且不能少于当前人数');
          if (!durations.has(duration)) return error(ws, '时长只能为不限时或1、2、3、5分钟');
          room.maxPlayers = maximum; room.durationSeconds = duration; room.players.forEach(p => { p.ready = false; }); broadcast(room, snapshot(room));
        } else if (m.type === 'kick') {
          if (room.started || room.hostId !== player.id) return error(ws, '只有等候房间的房主可以移除玩家');
          const target = room.players.find(p => p.id === m.playerId);
          if (!target || target === player || target.ready) return error(ws, '只能移除其他未准备的玩家');
          room.players = room.players.filter(p => p !== target); target.room = null;
          room.players.forEach(p => { p.ready = false; }); send(target.ws, { type: 'kicked', message: '房主已将你移出房间' }); broadcast(room, snapshot(room));
        } else if (m.type === 'state') {
          if (!room.started || m.matchId !== room.matchId || !Number.isSafeInteger(m.seq) || m.seq <= player.seq || player.finished) return;
          const reachedDeadline = room.durationSeconds > 0 && t >= room.endsAt;
          if (reachedDeadline) timeUp(room, room.matchId);
          const finalAtDeadline = reachedDeadline && t <= room.finalStateUntil && m.final === true;
          if (reachedDeadline && !finalAtDeadline) return;
          if (!validScore(m.score) || m.score < player.score || !Number.isInteger(m.hp) || m.hp < 0 || m.hp > 100 || typeof m.finished !== 'boolean' || (m.finished && m.hp !== 0 && !finalAtDeadline)) return error(ws, '对局状态不合法');
          if (m.final === true && (!finalAtDeadline || !m.finished)) return error(ws, '结算状态只能在服务器到时后提交');
          player.seq = m.seq; player.score = m.score; player.hp = m.hp; player.finished = m.finished; player.seen = t;
          broadcast(room, snapshot(room));
          settle(room);
        } else if (m.type === 'leave') leave(player);
        else error(ws, '不支持的消息类型');
      } catch { error(ws, '消息格式错误'); }
    });
  });
  const timer = schedule(() => {
    const t = now();
    for (const ws of wss.clients) { if (!ws.alive) ws.terminate(); else { ws.alive = false; ws.ping(); } }
    for (const room of rooms.values()) {
      if (room.started && room.durationSeconds > 0 && t >= room.endsAt) { timeUp(room, room.matchId); continue; }
      if ((!room.started && t - room.created > 10 * 60000) || (room.started && t - room.startedAt > 30 * 60000)) {
        abortRoom(room, '等待或对局超时，房间已关闭'); continue;
      }
      if (room.started) for (const player of room.players) if (room.started && player.connected && !player.finished && t - player.seen > 30000) {
        leave(player, '长时间未收到你的战斗状态，已退出本局');
        player.ws.close(1000, 'State timeout');
      }
    }
    for (const [key, entry] of rates) if (entry.until < t) rates.delete(key);
    pruneInvites();
  }, 15000); timer.unref();
  return {
    server,
    async listen(port = 8080, host = '0.0.0.0') { await new Promise((resolve, reject) => { server.once('error', reject); server.listen(port, host, resolve); }); return server.address(); },
    async close() { clearInterval(timer); for (const room of rooms.values()) cancelTimers(room); for (const ws of wss.clients) ws.terminate(); await new Promise(resolve => wss.close(resolve)); server.closeIdleConnections(); await new Promise(resolve => server.close(resolve)); }
  };
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const service = createService();
  const address = await service.listen(Number(process.env.PORT || 8080));
  console.log(`飞机大战服务器已启动，端口 ${address.port}；按 Ctrl+C 停止。`);
  process.once('SIGINT', async () => { await service.close(); process.exit(0); });
}
