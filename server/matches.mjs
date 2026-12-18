export const MAX_PLAYERS = 8;
export const MIN_PLAYERS = 2;

/** Tied scores share a place (1,1,3). Forfeits retain their score but cannot take a place. */
export function rankPlayers(players) {
  const ordered = players.map((p, index) => ({ p, index }))
    .sort((a, b) => Number(a.p.forfeited) - Number(b.p.forfeited) || b.p.score - a.p.score || a.index - b.index);
  let previousScore, previousRank;
  return ordered.map(({ p }, index) => {
    const rank = p.forfeited ? null : p.score === previousScore ? previousRank : index + 1;
    if (!p.forfeited) { previousScore = p.score; previousRank = rank; }
    return { id: p.id, name: p.name, ready: p.ready, score: p.score, hp: p.hp, finished: p.finished, connected: p.connected, forfeited: p.forfeited, rank };
  });
}
