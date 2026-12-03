import { scoreLabel } from "./chart.mjs";

export const LABELS = {
  play: "Play", practice: "Practice", spectate: "Spectate", games: "My games",
  leaderboard: "Leaderboard", profile: "Profile", game: "Game", admin: "Admin"
};
const REASONS = {
  TIMEOUT: "Time expired", TIMEOUT_DRAW: "Time expired · insufficient mating material",
  CHECKMATE: "Checkmate", STALEMATE: "Stalemate", INSUFFICIENT_MATERIAL: "Insufficient material",
  REPETITION: "Repetition", MOVE_LIMIT: "Move limit", RESIGNED: "Resignation",
  DRAW_AGREED: "Draw agreed", ADMIN_ABORTED: "Game aborted", ENGINE_UNAVAILABLE: "Stockfish stopped responding"
};

export const escape = (value) => String(value ?? "").replace(/[&<>"']/g, character =>
  ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[character]);
export const profileUrl = (name) => "#profile/" + encodeURIComponent(name);
export const gameUrl = (id) => "#game/" + encodeURIComponent(id);
export const gameTitle = (game) => escape(game.white) + " vs. " + escape(game.black);
export const dateLabel = (date) => new Date(date).toLocaleDateString(undefined, { month: "short", day: "numeric" });
export const avatar = (name, kind = "") => '<span class="avatar ' + kind + '" aria-hidden="true">' + escape(name[0]) + "</span>";
export const heading = (title, description = "", compact = false) =>
  '<div class="page-head' + (compact ? " compact" : "") + '"><h1>' + title + "</h1>" +
  (description ? "<p>" + description + "</p>" : "") + "</div>";

export function button(label, action, kind = "", disabled = false, value = "") {
  return '<button type="button" class="button ' + kind + '" data-action="' + action + '"' +
    (disabled ? " disabled" : "") + (value === "" ? "" : ' data-value="' + escape(value) + '"') + ">" + label + "</button>";
}

export function presentation(state, practice) {
  const { control, controls, level, levels, color, player, queue, status, matches } = state;
  const seeking = queue?.status === "QUEUED";
  const ready = player?.role === "PLAYER";
  const allow = !player || ready;
  const tabs = '<div class="tabset" aria-label="Game modes"><a href="#play"' + (practice ? "" : ' aria-current="page"') +
    '>Rated online</a><a href="#practice"' + (practice ? ' aria-current="page"' : "") + ">vs Stockfish</a></div>";
  const menu = practice
    ? '<span class="panel-label">Difficulty</span><div class="controls">' + levels.levels.map(option =>
      optionButton(option.name, "Level " + option.number, "level", option.number, level === option.number)).join("") +
      '</div><span class="panel-label">Play as</span><div class="color-options">' +
      ["WHITE", "BLACK"].map(side => '<button type="button" class="button" data-action="color" data-value="' +
        side + '" aria-pressed="' + (color === side) + '">' + (side === "WHITE" ? "White" : "Black") + "</button>").join("") + "</div>"
    : '<span class="panel-label">Time control</span><div class="controls">' + controls.map(option =>
      optionButton(option.id, option.label, "control", option.id, control === option.id, seeking)).join("") + "</div>";
  const mainAction = practice ? button("Start practice", "practice", "primary block", !levels.available || !allow)
    : seeking ? button("Cancel search", "unqueue", "block") : button("Find a match", "queue", "primary block", !allow || !controls.length);

  let note = "";
  if (!allow) note = "A player account is required to play.";
  else if (practice && !levels.available) note = "Stockfish is unavailable on the server.";
  else if (seeking && !practice) note = "Searching for an opponent · " + queue.timeControl;
  if (status?.message) note = status.message;
  const active = matches.filter(match => match.status === "ACTIVE").slice(0, 3);
  const live = active.length ? active.map(match => '<a class="preview-row" href="' + gameUrl(match.id) + '"><strong>' +
    gameTitle(match) + '</strong><span>' + escape(match.timeControl) + "</span></a>").join("")
    : '<p class="empty small">No rated games in progress.</p>';

  return heading(practice ? "Practice with Stockfish" : "Play chess",
    practice ? "Choose your level and play at your own pace." : "Find a rated opponent or train with Stockfish.") +
    '<div class="board-layout lobby-layout"><section class="board-column"><div class="board-frame"><div class="board" id="board" ' +
    'aria-label="Chess starting position"></div></div><div class="board-caption"><span><i class="color-key"></i>White to move</span>' +
    '<span>Starting position</span></div></section><aside><section class="panel lobby-settings">' +
    tabs + "<h2>" + (practice ? "Engine practice" : "New rated match") + "</h2>" +
    '<p class="muted small">' + (practice ? "Untimed games with six engine levels." : "Matched by rating and time control.") + "</p>" +
    menu + mainAction + '<p class="status-line' + (status?.error ? ' error' : '') + '" role="status">' + escape(note) +
    '</p></section><section class="panel lobby-live"><h2>Live games</h2>' + live +
    '<div class="panel-footer"><a class="text-link small" href="#spectate">Browse games</a></div></section></aside></div>';
}

function optionButton(label, meta, action, value, selected, disabled) {
  return '<button type="button" class="option" data-action="' + action + '" data-value="' + escape(value) +
    '" aria-pressed="' + selected + '"' + (disabled ? " disabled" : "") + "><strong>" + escape(label) +
    "</strong><small>" + escape(meta) + "</small></button>";
}

export function gameView(state) {
  const { game, connection, player, flipped, cursor, analysis, pending } = state;
  const live = game.status === "ACTIVE";
  const side = game.white === player?.username ? "WHITE" : game.black === player?.username ? "BLACK" : "";
  const top = flipped ? "WHITE" : "BLACK";
  const bottom = flipped ? "BLACK" : "WHITE";
  const canPlay = live && side && player?.role === "PLAYER";
  let attention = live ? (game.turn === side ? "Your turn" : game.turn === "WHITE" ? "White to move" : "Black to move") : REASONS[game.reason];
  if (live && game.mode === "PRACTICE" && (game.turn === "WHITE" ? game.white : game.black) === "Stockfish") attention = "Stockfish is thinking…";
  if (live && game.check) attention += " · check";
  if (pending) attention = "Sending move…";
  let actions = canPlay ? button("Resign", "resign", "ghost danger") : "";
  if (canPlay && game.mode === "RATED") {
    if (game.drawOfferedBy && game.drawOfferedBy !== player.username) {
      actions += button("Accept draw", "draw", "", false, "accept") + button("Decline", "draw", "ghost", false, "decline");
    } else if (!game.drawOfferedBy) {
      actions += button("Offer draw", "draw", "ghost", false, "offer");
    }
    if (game.turn === side) actions += button("Claim draw", "draw", "ghost", false, "claim");
  }
  if (player?.role === "ADMIN" && live) actions += button("Abort game", "abort", "danger");
  if (game.reason === "ENGINE_UNAVAILABLE" && side && player?.role === "PLAYER") {
    actions += '<a class="button primary" href="#practice">New practice game</a>';
  }
  if (game.drawOfferedBy === player?.username) actions += '<span class="muted small">Draw offer sent</span>';

  const result = game.result === "WHITE_WIN" ? "White wins" : game.result === "BLACK_WIN" ? "Black wins" :
    game.result === "DRAW" ? "Draw" : "Game aborted";
  const score = side === "BLACK" ? -game.whiteDelta : game.whiteDelta;
  const rating = game.whiteDelta != null ? (side ? " · " + signed(score) + " Elo" :
    " · White " + signed(game.whiteDelta) + " / Black " + signed(-game.whiteDelta) + " Elo") : "";

  const info = game.mode === "RATED" ? "Rated match · " + escape(game.timeControl) : "Untimed practice · Stockfish level " + game.engineLevel;
  return heading(gameTitle(game), info, true) + '<div class="board-layout game-layout"><section class="board-column">' +
    playerStrip(game, top, false) + '<div class="board-frame"><div class="board" id="board" aria-label="Chessboard"></div></div>' +
    playerStrip(game, bottom, true) + '<div class="board-caption"><span>' +
    (cursor !== game.moves.length ? "Replay · ply " + cursor : live ? "Current position" : "Final position") + "</span>" +
    button("Flip board", "flip", "ghost") + '</div></section><aside><section class="panel"><div class="game-status">' +
    '<h2>' + (live ? "Game in progress" : "Game review") + '</h2><span class="link-pill' +
    (connection === "Live" ? ' live' : '') + '" id="connection">' + (live ? escape(connection) : "") + '</span></div>' +
    '<p class="muted small" id="game-attention">' + escape(attention) + "</p>" +
    (live ? "" : '<div class="result-banner">' + result + escape(rating) + '</div>') +
    moveList(game, cursor) + '<div class="replay" aria-label="Replay controls">' +
    button("Start", "seek", "ghost", cursor === 0, "start") + button("Back", "seek", "ghost", cursor === 0, "back") +
    button("Next", "seek", "ghost", cursor === game.moves.length, "next") +
    button(live ? "Live" : "End", "seek", "ghost", cursor === game.moves.length, "end") + '</div>' +
    (actions ? '<div class="actions">' + actions + '</div>' : '') + '</section>' +
    (live ? "" : review(game, analysis, cursor, player)) + '</aside></div>';
}

function signed(number) { return (number > 0 ? "+" : "") + number; }

function playerStrip(game, side, bottom) {
  const white = side === "WHITE";
  const name = white ? game.white : game.black;
  const rating = white ? game.whiteRating : game.blackRating;
  const engine = name === "Stockfish";
  const label = avatar(name, engine ? "engine" : white ? "" : "dark") + "<span>" + escape(name) + "</span>";
  return '<div class="player-strip' + (bottom ? " bottom" : "") + '">' +
    (engine ? '<span class="profile-link">' + label + "</span>" :
      '<a class="profile-link" href="' + profileUrl(name) + '">' + label + "</a>") +
    (rating ? '<span class="session-rating">' + rating + "</span>" : "") +
    (game.clock ? '<time class="clock" data-clock="' + side + '">–:––</time>' :
      '<span class="muted small">' + (white ? "White" : "Black") + "</span>") + "</div>";
}

function moveList(game, cursor) {
  let rows = "";
  const move = (entry) => entry ? '<button type="button" data-action="seek" data-value="' + entry.ply + '"' +
    (cursor === entry.ply ? ' aria-current="step"' : "") + '>' + escape(entry.san) + "</button>" : "<span></span>";
  for (let i = 0; i < game.moves.length; i += 2) {
    rows += '<div class="move-row"><span class="number">' + (i / 2 + 1) + ".</span>" + move(game.moves[i]) + move(game.moves[i + 1]) + "</div>";
  }
  return '<div class="move-list" id="move-list" aria-label="Move list">' + (rows || '<p class="muted small">No moves played.</p>') + "</div>";
}

function review(game, analysis, cursor, player) {
  const active = analysis?.status === "QUEUED" || analysis?.status === "RUNNING";
  let detail;
  if (!analysis) detail = '<p class="muted small">Checking analysis…</p>';
  else if (analysis.status === "COMPLETE") detail = '<canvas class="chart" id="eval-chart" role="img" aria-label="Game evaluation"></canvas>' +
    '<div class="chart-caption"><span class="muted small">White’s perspective</span><strong>' +
    escape(scoreLabel(analysis.scores[cursor])) + '</strong></div>';
  else if (active) detail = '<p class="muted small" role="status">Stockfish is evaluating each move…</p>';
  else detail = '<p class="muted small">' + escape(analysis.error || "Evaluate each position with Stockfish.") + '</p>';
  const canAnalyze = analysis && !active && analysis.status !== "COMPLETE";
  return '<section class="panel"><h2>Evaluation</h2>' + detail + '<div class="actions">' +
    (canAnalyze ? button(player ? "Analyze game" : "Sign in to analyze", "analyze", "primary") : "") +
    '<a class="button ghost" href="/api/games/' + escape(game.id) + '/pgn" download>Export PGN</a></div></section>';
}

export function gameList(matches, empty, admin = false) {
  if (!matches.length) return '<p class="empty">' + empty + "</p>";
  return matches.map(item => '<div class="list-row"><a href="' + gameUrl(item.id) + '"><strong>' + gameTitle(item) +
    '</strong><span class="row-meta">' + (item.timeControl ? "Rated · " + escape(item.timeControl) : "Practice") +
    ' · ' + dateLabel(item.createdAt) + '</span></a><span class="' + (item.status === "ACTIVE" ? "inline-result" : "muted") +
    '">' + (item.status === "ACTIVE" ? "In progress" : escape(REASONS[item.reason] ?? "Finished")) +
    '</span>' + (admin && item.status === "ACTIVE" ? button("Abort", "abort", "danger", false, item.id) :
      '<a class="button ghost" href="' + gameUrl(item.id) + '">' + (item.status === "ACTIVE" ? "Open" : "Replay") + "</a>") + "</div>").join("");
}

export function profileView({ player, ratings }) {
  return heading("Player profile") + '<section class="panel list-panel"><div class="profile-banner">' + avatar(player.username) +
    '<div><h2>' + escape(player.username) + '</h2><p class="muted small">' + escape(player.role.toLowerCase()) +
    '</p></div></div><div class="stats">' + [["Rating", player.rating], ["Wins", player.wins], ["Losses", player.losses], ["Draws", player.draws]]
      .map(([label, value]) => '<div class="stat"><b>' + value + '</b><span>' + label + "</span></div>").join("") + '</div></section>' +
    '<section class="panel list-panel"><h2>Rating history</h2>' + (ratings.length ? ratings.map(entry =>
      '<div class="list-row"><a href="' + gameUrl(entry.matchId) + '"><strong>Rated match</strong><span class="row-meta">' +
      dateLabel(entry.recordedAt) + '</span></a><span class="inline-result">' + signed(entry.afterRating - entry.beforeRating) +
      ' Elo</span><span>' + entry.afterRating + '</span></div>').join("") : '<p class="empty">No rated results yet.</p>') + "</section>";
}

export function leaderboardView(players) {
  return heading("Leaderboard", "Highest Elo ratings in the arena.") + '<section class="panel list-panel">' +
    (players.length ? players.map((player, index) => '<div class="list-row board-rank"><span class="rank">' + (index + 1) +
      '</span><a class="profile-link" href="' + profileUrl(player.username) + '">' + avatar(player.username) + '<span>' +
      escape(player.username) + '</span></a><strong class="inline-result">' + player.rating + ' Elo</strong></div>').join("") :
      '<p class="empty">No players have joined yet.</p>') + "</section>";
}
