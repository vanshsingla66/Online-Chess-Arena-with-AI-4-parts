import { api, GameSocket } from "./api.mjs";
import { paintBoard, pieceCanvas, PIECE_NAMES, START_FEN } from "./board.mjs";
import { drawChart } from "./chart.mjs";
import {
  LABELS, avatar, button, escape, gameList, gameUrl, gameView, heading,
  leaderboardView, presentation, profileUrl, profileView
} from "./views.mjs";

const page = document.querySelector("#page");
const session = document.querySelector("#session");
const auth = document.querySelector("#auth");
const choice = document.querySelector("#choice");
const state = {
  view: "play", arg: "", player: null, controls: [], control: "3+2",
  levels: { available: false, levels: [] }, level: 2, color: "WHITE", matches: [],
  queue: null, status: null, game: null, cursor: 0, flipped: false, selected: null,
  connection: "", analysis: null, pending: null
};
let socket;
let routeVersion = 0;
let toastTimer;
let queuePolling = false;
let queueBusy = false;
let queueVersion = 0;
let signingOut = false;
let afterAuth;
let authMode;
let afterConfirm;
let promotion;
let refreshBusy = false;
let lastListUpdate = 0;
let lastSync = 0;

function announce(message, error = false) {
  const toast = document.querySelector("#toast");
  toast.textContent = message;
  toast.dataset.type = error ? "error" : "info";
  toast.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { toast.hidden = true; }, 4500);
}

function go(hash) {
  if (location.hash === hash) loadRoute();
  else location.hash = hash;
}

function currentRoute() {
  const [name, param = ""] = location.hash.slice(1).split("/");
  if (!Object.hasOwn(LABELS, name)) return ["play", ""];
  try {
    const value = decodeURIComponent(param);
    return [name, name === "game" ? value.toLowerCase() : value];
  } catch {
    return ["play", ""];
  }
}

async function refreshSession() {
  state.player = (await api("/session")).player;
  renderSession();
}

function renderSession() {
  session.innerHTML = state.player ? '<a class="profile-link" href="' + profileUrl(state.player.username) + '">' +
    avatar(state.player.username) + "<span>" + escape(state.player.username) + "</span></a>" +
    (state.player.role === "PLAYER" ? '<span class="session-rating">' + state.player.rating + "</span>" : "") +
    button("Sign out", "logout", "ghost") :
    button("Sign in", "signin", "ghost") + button("Create account", "register", "primary");
  document.querySelector('[data-nav="admin"]').hidden = state.player?.role !== "ADMIN";
}

function chrome() {
  document.querySelector("#breadcrumb").textContent = LABELS[state.view];
  document.querySelectorAll("[data-nav]").forEach(link => {
    if (link.dataset.nav === state.view) link.setAttribute("aria-current", "page");
    else link.removeAttribute("aria-current");
  });
}

async function loadRoute() {
  const [view, arg] = currentRoute();
  const generation = ++routeVersion;
  socket?.close();
  socket = undefined;
  if (choice.open) choice.close();
  state.view = view;
  state.arg = arg;
  state.status = null;
  state.selected = null;
  state.pending = null;
  state.game = null;
  state.analysis = null;
  state.connection = "";
  chrome();
  page.setAttribute("aria-busy", "true");

  try {
    if (view === "play" || view === "practice") {
      renderLobby();
      const [controls, levels, matches] = await Promise.all([
        api("/time-controls"), api("/practice/levels"), api("/games")
      ]);
      if (generation !== routeVersion) return;
      Object.assign(state, { controls, levels, matches });
      renderLobby();
      if (view === "play") pollQueue();
    } else if (view === "game") {
      page.innerHTML = '<p class="muted">Loading the game…</p>';
      const snapshot = await api("/games/" + encodeURIComponent(arg));
      if (generation !== routeVersion) return;
      state.flipped = snapshot.black === state.player?.username;
      state.cursor = snapshot.moves.length;
      acceptSnapshot(snapshot);
      lastSync = Date.now();
      if (snapshot.status === "ACTIVE") startSocket(snapshot.id);
    } else {
      await renderListRoute(generation);
    }
  } catch (error) {
    if (generation === routeVersion) {
      page.innerHTML = heading(LABELS[view]) + '<section class="panel"><p class="status-line error">' +
        escape(error.message) + '</p><div class="actions">' + button("Try again", "retry") + "</div></section>";
    }
  } finally {
    if (generation === routeVersion) page.removeAttribute("aria-busy");
  }
}

function renderLobby() {
  setContent(presentation(state, state.view === "practice"));
  paintBoard(document.querySelector("#board"), { fen: START_FEN, flipped: false });
}

async function renderListRoute(generation = routeVersion) {
  const view = state.view;
  let html;
  if (view === "spectate") {
    const games = await api("/games");
    html = heading("Spectate", "Watch rated games or replay completed matches.") +
      '<section class="panel list-panel"><h2>Live matches</h2>' +
      gameList(games.filter(item => item.status === "ACTIVE"), "No rated games in progress.") + '</section>' +
      '<section class="panel list-panel"><h2>Recent results</h2>' +
      gameList(games.filter(item => item.status === "FINISHED"), "No completed rated matches.") + "</section>";
  } else if (view === "games") {
    html = heading("My games", "Resume a match or replay a finished game.") + '<section class="panel list-panel">' +
      (state.player ? gameList(await api("/my-games"), "You have no games yet.") :
        '<p class="empty">Sign in to see your games.</p>' + button("Sign in", "signin", "primary")) + "</section>";
  } else if (view === "leaderboard") {
    html = leaderboardView(await api("/players"));
  } else if (view === "profile") {
    const username = state.arg || state.player?.username;
    html = username ? profileView(await api("/players/" + encodeURIComponent(username))) :
      heading("Player profile") + '<section class="panel"><p class="empty">Sign in to see your profile.</p>' +
      button("Sign in", "signin", "primary") + "</section>";
  } else if (view === "admin") {
    html = heading("Admin", "View matches and abort an active game if needed.") + '<section class="panel list-panel"><h2>Matches</h2>' +
      gameList(await api("/admin/games"), "There are no matches.", true) + "</section>";
  }
  if (generation === routeVersion && html) setContent(html);
}

function setContent(html) {
  const focus = page.contains(document.activeElement) ? document.activeElement.dataset : {};
  page.innerHTML = html;
  if (focus.action) {
    const selector = '[data-action="' + CSS.escape(focus.action) + '"]';
    const same = [...page.querySelectorAll(selector)].find(element =>
      element.dataset.value === focus.value && element.dataset.square === focus.square);
    if (same && !same.disabled) same.focus({ preventScroll: true });
  }
}

function startSocket(id) {
  const active = () => state.view === "game" && state.game?.id === id;
  socket = new GameSocket(id, {
    connection(status) {
      if (!active()) return;
      state.connection = status;
      const label = document.querySelector("#connection");
      if (label) {
        label.textContent = status;
        label.classList.toggle("live", status === "Live");
      }
    },
    snapshot(snapshot) {
      if (active()) acceptSnapshot(snapshot);
    },
    sync() {
      if (active()) syncGame();
    },
    error(message) {
      if (!active()) return;
      state.pending = null;
      renderGame();
      announce(message, true);
      syncGame();
    }
  });
}

function acceptSnapshot(incoming) {
  if (incoming.id !== state.arg) return;
  const previous = state.game;
  if (previous && (incoming.revision < previous.revision ||
      (incoming.revision === previous.revision && incoming.clock?.serverTime < previous.clock?.serverTime))) return;

  if (!previous || state.cursor === previous.moves.length) state.cursor = incoming.moves.length;
  if (state.pending && (incoming.moves.length > state.pending.expectedPly || incoming.status !== "ACTIVE")) state.pending = null;
  const changed = previous?.revision !== incoming.revision;
  if (changed) state.selected = null;
  state.game = incoming;
  state.syncedAt = performance.now();
  lastSync = Date.now();

  if (changed) renderGame();
  else updateClocks();
  if (incoming.status === "FINISHED" && previous?.status !== "FINISHED") {
    socket?.close();
    socket = undefined;
    if (choice.open) choice.close();
    loadAnalysis();
    if (state.player) refreshSession().catch(() => {});
  }
}

function ownTurn() {
  const game = state.game;
  if (!game || game.status !== "ACTIVE" || state.pending || state.cursor !== game.moves.length) return false;
  return state.player?.role === "PLAYER" && state.player.username === (game.turn === "WHITE" ? game.white : game.black);
}

function renderGame() {
  if (!state.game) return;
  setContent(gameView(state));
  renderBoard();
  updateClocks();
  document.querySelector('#move-list [aria-current="step"]')?.scrollIntoView({ block: "nearest", container: "nearest" });
  renderEvaluation();
}

function renderEvaluation() {
  const canvas = document.querySelector("#eval-chart");
  if (canvas) drawChart(canvas, state.analysis.scores, state.cursor, seek, state.game.result);
}

function renderBoard() {
  const { game, cursor, flipped, selected } = state;
  const livePosition = cursor === game.moves.length;
  const at = game.moves[cursor - 1];
  const fen = cursor === 0 ? START_FEN : at.fen;
  const board = document.querySelector("#board");
  if (!board) return;
  paintBoard(board, {
    fen, flipped, selected, legal: game.legalMoves,
    last: at ? [at.uci.slice(0, 2), at.uci.slice(2, 4)] : [],
    active: ownTurn(), check: livePosition && game.check
  });
}

function updateClocks() {
  const game = state.game;
  if (!game?.clock) return;
  for (const clock of page.querySelectorAll("[data-clock]")) {
    const side = clock.dataset.clock;
    const ticking = game.status === "ACTIVE" && game.turn === side;
    const base = side === "WHITE" ? game.clock.whiteMillis : game.clock.blackMillis;
    const millis = Math.max(0, base - (ticking ? performance.now() - state.syncedAt : 0));
    const seconds = Math.ceil(millis / 1000);
    clock.textContent = Math.floor(seconds / 60) + ":" + String(seconds % 60).padStart(2, "0");
    clock.classList.toggle("running", ticking);
    clock.classList.toggle("urgent", ticking && millis < 10_000);
  }
}

async function syncGame() {
  const id = state.game?.id;
  if (!id) return;
  try {
    const snapshot = await api("/games/" + encodeURIComponent(id));
    if (state.view === "game" && state.arg === id) acceptSnapshot(snapshot);
  } catch {
    // WebSocket retries and the periodic snapshot both use this path.
  }
}

function seek(value) {
  const size = state.game.moves.length;
  const steps = { start: 0, back: state.cursor - 1, next: state.cursor + 1, end: size };
  state.cursor = Math.min(size, Math.max(0, Object.hasOwn(steps, value) ? steps[value] : Number(value)));
  state.selected = null;
  renderGame();
}

function selectSquare(square) {
  if (!ownTurn()) return;
  if (state.selected === square) {
    state.selected = null;
    renderBoard();
    return;
  }
  const matches = state.selected
    ? state.game.legalMoves.filter(move => move.slice(0, 4) === state.selected + square) : [];
  if (matches.length > 1) {
    promotion = matches;
    choice.innerHTML = '<div class="dialog-head"><h2 id="choice-title">Promote pawn</h2>' + button("Cancel", "close-choice", "ghost") +
      '</div><div class="promotion">' + matches.map(move => '<button type="button" class="button" data-action="promote" data-value="' +
      move + '">' + PIECE_NAMES[move.at(-1)] + '</button>').join("") + "</div>";
    choice.querySelectorAll("[data-action=promote]").forEach(item => {
      const symbol = item.dataset.value.at(-1);
      item.prepend(pieceCanvas(state.game.turn === "WHITE" ? symbol.toUpperCase() : symbol));
    });
    choice.showModal();
  } else if (matches.length === 1) {
    sendMove(matches[0]);
  } else {
    state.selected = state.game.legalMoves.some(move => move.startsWith(square)) ? square : null;
    renderBoard();
  }
}

async function sendMove(uci) {
  if (!ownTurn()) return;
  const id = state.game.id;
  const payload = { uci, expectedPly: state.game.moves.length };
  state.pending = payload;
  renderGame();
  if (socket?.move(payload)) {
    await new Promise(resolve => setTimeout(resolve, 1350));
    if (state.pending !== payload) return;
    await syncGame();
    if (state.pending !== payload) return;
  }

  try {
    const snapshot = await api("/games/" + id + "/move", { method: "POST", data: payload });
    if (state.arg === id) acceptSnapshot(snapshot);
  } catch (error) {
    if (state.pending === payload) {
      state.pending = null;
      renderGame();
      announce(error.message, true);
      syncGame();
    }
  }
}

function openAuth(mode, continuation) {
  afterAuth = continuation;
  authMode = mode;
  renderAuth();
  if (!auth.open) auth.showModal();
}

function renderAuth() {
  const create = authMode === "register";
  auth.innerHTML = '<div class="dialog-head"><h2 id="auth-title">' + (create ? "Create an account" : "Sign in") +
    '</h2>' + button("Close", "close-auth", "ghost") + '</div><form id="auth-form">' +
    '<label>Username<input name="username" required autofocus autocomplete="username"' +
    (create ? ' pattern="[a-zA-Z][a-zA-Z0-9_]{2,19}" title="3–20 letters, numbers, or underscores, starting with a letter"' : "") + '></label>' +
    '<label>Password<input name="password" type="password" required ' +
    (create ? 'minlength="8" autocomplete="new-password"' : 'autocomplete="current-password"') + '></label>' +
    (create ? '<label>Account type<select name="role"><option value="PLAYER">Player</option><option value="SPECTATOR">Spectator</option></select></label>' : "") +
    '<p class="form-error" role="alert" hidden></p><button class="button primary block" type="submit">' +
    (create ? "Create account" : "Sign in") + '</button></form><div class="switch">' +
    button(create ? "Already have an account? Sign in" : "New here? Create an account", "switch-auth", "ghost") + "</div>";
}

async function submitAuth(form) {
  const values = new FormData(form);
  const name = values.get("username");
  const password = values.get("password");
  const submit = form.querySelector("[type=submit]");
  const errorLine = form.querySelector(".form-error");
  submit.disabled = true;
  errorLine.hidden = true;
  try {
    if (authMode === "register") {
      await api("/register", { method: "POST", data: { username: name, password, role: values.get("role") } });
    }
    await api("/login", { method: "POST", form: new URLSearchParams({ username: name, password }) });
    await refreshSession();
    const continuation = afterAuth;
    afterAuth = null;
    auth.close();
    if (state.view === "play" || state.view === "practice") renderLobby();
    if (continuation) await continuation();
    else loadRoute();
  } catch (error) {
    errorLine.textContent = error.message;
    errorLine.hidden = false;
  } finally {
    submit.disabled = false;
  }
}

function asPlayer(action) {
  if (!state.player) return openAuth("signin", () => asPlayer(action));
  if (state.player.role !== "PLAYER") return announce("A player account is required to play.", true);
  return action();
}

async function queueCall(method, data) {
  const polling = method === "GET";
  if (signingOut || queueBusy || (polling && queuePolling)) return;
  if (polling) queuePolling = true;
  else queueBusy = true;
  const version = ++queueVersion;
  state.status = null;
  try {
    const previous = state.queue?.status;
    const response = await api("/matchmaking", { method, data });
    if (version !== queueVersion) return;
    state.queue = response;
    if (response.status === "MATCHED" && (method !== "GET" || state.view === "play" || previous === "QUEUED")) {
      state.queue = null;
      go(gameUrl(response.gameId));
    } else if (previous !== response.status && state.view === "play") {
      renderLobby();
    }
  } catch (error) {
    if (!polling && version === queueVersion) {
      state.status = { message: error.message, error: true };
      if (state.view === "play") renderLobby();
    }
  } finally {
    if (polling) queuePolling = false;
    else queueBusy = false;
  }
}

function pollQueue() {
  if (state.player?.role === "PLAYER" && (state.view === "play" || state.queue?.status === "QUEUED")) {
    queueCall("GET");
  }
}

async function practice() {
  const game = await api("/practice", { method: "POST", data: { level: state.level, color: state.color } });
  go(gameUrl(game.id));
}

async function loadAnalysis(request = false) {
  const id = state.game?.id;
  if (!id) return;
  try {
    const assessment = await api("/games/" + id + "/analysis", request ? { method: "POST" } : {});
    if (state.game?.id !== id) return;
    const changed = state.analysis?.status !== assessment.status;
    state.analysis = assessment;
    if (changed) renderGame();
  } catch (error) {
    if (request) announce(error.message, true);
    else if (state.game?.id === id && !state.analysis) {
      state.analysis = { status: "FAILED", error: error.message };
      renderGame();
    }
  }
}

function confirm(title, label, callback) {
  afterConfirm = callback;
  choice.innerHTML = '<div class="dialog-head"><h2 id="choice-title">' + escape(title) +
    '</h2></div><div class="actions">' + button("Cancel", "close-choice", "ghost") +
    button(label, "confirm", "danger") + "</div>";
  choice.showModal();
}

async function gameAction(action, data) {
  const id = state.game?.id;
  if (!id) return;
  const snapshot = await api("/games/" + id + "/" + action, { method: "POST", data });
  if (state.arg === id) acceptSnapshot(snapshot);
}

async function abortGame(id) {
  const snapshot = await api("/admin/games/" + id + "/abort", { method: "POST" });
  if (state.view === "game" && state.arg === id) acceptSnapshot(snapshot);
  else await renderListRoute();
}

async function click(target) {
  const action = target.dataset.action;
  const value = target.dataset.value;
  switch (action) {
    case "signin": openAuth("signin"); break;
    case "register": openAuth("register"); break;
    case "switch-auth": authMode = authMode === "register" ? "signin" : "register"; renderAuth(); break;
    case "close-auth": auth.close(); break;
    case "logout":
      if (signingOut) break;
      signingOut = true;
      queueVersion++;
      try {
        await api("/logout", { method: "POST" });
        state.queue = null;
        await refreshSession();
      } finally {
        signingOut = false;
      }
      go("#play");
      break;
    case "control": state.control = value; state.status = null; renderLobby(); break;
    case "level": state.level = Number(value); renderLobby(); break;
    case "color": state.color = value; renderLobby(); break;
    case "queue": await asPlayer(() => queueCall("POST", { timeControl: state.control })); break;
    case "unqueue": await queueCall("DELETE"); break;
    case "practice": await asPlayer(practice); break;
    case "retry": await loadRoute(); break;
    case "square": selectSquare(target.dataset.square); break;
    case "seek": seek(value); break;
    case "flip": state.flipped = !state.flipped; renderGame(); break;
    case "promote": {
      const move = promotion?.includes(value) ? value : null;
      choice.close();
      if (move) await sendMove(move);
      break;
    }
    case "close-choice": choice.close(); break;
    case "confirm": {
      const continuation = afterConfirm;
      choice.close();
      if (continuation) await continuation();
      break;
    }
    case "resign": confirm("Resign this game?", "Resign", () => gameAction("resign")); break;
    case "draw": await gameAction("draw", { action: value }); break;
    case "abort": {
      const id = value || state.game?.id;
      confirm("Abort this game?", "Abort game", () => abortGame(id));
      break;
    }
    case "analyze": if (state.player) await loadAnalysis(true); else openAuth("signin", () => loadAnalysis(true)); break;
  }
}

document.addEventListener("click", event => {
  const target = event.target.closest("[data-action]");
  if (target && !target.disabled) click(target).catch(error => announce(error.message, true));
});
document.addEventListener("submit", event => {
  if (event.target.id !== "auth-form") return;
  event.preventDefault();
  submitAuth(event.target);
});
document.addEventListener("keydown", event => {
  const focused = event.target.closest("button[data-square]");
  const directions = { ArrowUp: [-1, 0], ArrowDown: [1, 0], ArrowLeft: [0, -1], ArrowRight: [0, 1] };
  if (!focused || !Object.hasOwn(directions, event.key)) return;
  event.preventDefault();
  const [row, col] = directions[event.key];
  const next = page.querySelector('[data-row="' + (Number(focused.dataset.row) + row) +
    '"][data-col="' + (Number(focused.dataset.col) + col) + '"]');
  if (next) {
    focused.tabIndex = -1;
    next.tabIndex = 0;
    next.focus();
  }
});
auth.addEventListener("close", () => { afterAuth = null; });
choice.addEventListener("close", () => { afterConfirm = null; promotion = null; });
window.addEventListener("hashchange", loadRoute);
window.addEventListener("resize", renderEvaluation);
document.addEventListener("visibilitychange", () => {
  if (!document.hidden && state.game?.status === "ACTIVE") syncGame();
});

setInterval(updateClocks, 100);
setInterval(() => {
  pollQueue();
  if (state.game?.status === "ACTIVE" && Date.now() - lastSync > (socket?.connected ? 4500 : 1500)) syncGame();
  if (["QUEUED", "RUNNING"].includes(state.analysis?.status)) loadAnalysis();
}, 1050);
setInterval(async () => {
  if (refreshBusy || Date.now() - lastListUpdate < 5000) return;
  refreshBusy = true;
  lastListUpdate = Date.now();
  const generation = routeVersion;
  try {
    if (state.view === "play" || state.view === "practice") {
      const matches = await api("/games");
      if (generation === routeVersion && JSON.stringify(matches) !== JSON.stringify(state.matches)) {
        state.matches = matches;
        renderLobby();
      }
    } else if (state.view === "spectate" || (state.view === "admin" && state.player?.role === "ADMIN")) {
      await renderListRoute(generation);
    }
  } catch {
    // Leave the last successful listing visible while offline.
  } finally {
    refreshBusy = false;
  }
}, 5500);

await refreshSession().catch(error => announce(error.message, true));
await loadRoute();
