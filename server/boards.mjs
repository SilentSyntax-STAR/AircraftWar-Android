const modes = new Set(['STANDARD', 'TIMED', 'BOSS_RUSH', 'NO_PROPS', 'MULTIPLAYER', ...[60,120,180,300].map(s => 'MULTI_TIMED_' + s), ...Array.from({ length: 5 }, (_, i) => 'CAMPAIGN_' + (i + 1))]);
export const canonicalMode = mode => mode === 'SOLO' || !mode ? 'STANDARD' : mode === 'ONLINE' ? 'MULTIPLAYER' : mode;
export const validMode = mode => modes.has(mode);

/** Monday 00:00 in Asia/Shanghai. Store timestamps as UTC; never trust a client-supplied date. */
export function weekStart(time) {
  const shifted = new Date(time + 8 * 3600000);
  const midnight = Date.UTC(shifted.getUTCFullYear(), shifted.getUTCMonth(), shifted.getUTCDate());
  return midnight - ((shifted.getUTCDay() + 6) % 7) * 86400000 - 8 * 3600000;
}
export function leaderboard(records, { difficulty, mode, period, scope, player, now }) {
  const start = weekStart(now), allowed = scope === 'friends' ? new Set([player.id, ...player.friends]) : null;
  const best = new Map();
  const compare = (a, b) => b.score - a.score || a.time.localeCompare(b.time) || a.id.localeCompare(b.id);
  for (const row of records) {
    if (row.difficulty !== difficulty || canonicalMode(row.mode) !== mode || (allowed && !allowed.has(row.playerId))) continue;
    const time = Date.parse(row.time);
    if (period === 'week' && (!Number.isFinite(time) || time < start || time > now)) continue;
    const previous = best.get(row.playerId);
    if (!previous || compare(row, previous) < 0) best.set(row.playerId, { ...row, mode });
  }
  const rows = [...best.values()].sort(compare).map((r, i) => ({ ...r, rank: i + 1 }));
  const mine = player ? rows.find(r => r.playerId === player.id) : null;
  return { records: rows.slice(0, 100), totalPlayers: rows.length, myRank: mine?.rank ?? null, myBest: mine?.score ?? null, weekStart: new Date(start).toISOString() };
}
