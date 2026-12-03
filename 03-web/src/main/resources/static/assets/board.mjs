export const START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
export const PIECE_NAMES = { p: "pawn", n: "knight", b: "bishop", r: "rook", q: "queen", k: "king" };
const FILES = "abcdefgh";
const LOOKS = {
  p: "M19 34 Q21 31 22 25 A6 6 0 1 1 26 25 Q27 31 29 34 Z",
  n: "M13 34 Q13 28 19 24 L14 25 L11 21 L17 16 L19 10 L23 14 Q32 13 35 25 L35 34 Z",
  b: "M14 34 Q20 30 21 26 Q15 24 18 19 L24 12 L30 19 Q33 24 27 26 Q28 30 34 34 Z",
  r: "M13 15 H18 V20 H21 V15 H27 V20 H30 V15 H35 V23 L31 27 V34 H17 V27 L13 23 Z",
  q: "M12 18 L19 24 L24 15 L29 24 L36 18 L32 32 H16 Z",
  k: "M15 33 Q15 29 12 24 Q11 19 16 18 Q20 17 24 23 Q28 17 32 18 Q37 19 36 24 Q33 29 33 33 Z"
};
const BASE = "M15 32 H33 L35 36 Q39 37 38 40 H10 Q9 37 13 36 Z";

export function pieceCanvas(symbol) {
  const canvas = document.createElement("canvas");
  canvas.width = canvas.height = 144;
  canvas.className = "piece";
  const ctx = canvas.getContext("2d");
  ctx.scale(3, 3);
  const light = symbol === symbol.toUpperCase();
  const piece = symbol.toLowerCase();
  const ink = light ? "#403e29" : "#10160e";
  const inlay = light ? "#9a8966" : "#899579";
  const fill = ctx.createLinearGradient(8, 10, 36, 42);
  fill.addColorStop(0, light ? "#fff4cf" : "#515a45");
  fill.addColorStop(1, light ? "#d3bd83" : "#272f24");
  ctx.lineJoin = ctx.lineCap = "round";
  ctx.lineWidth = 1.6;
  ctx.strokeStyle = ink;
  ctx.fillStyle = fill;

  const paint = (path) => { const shape = new Path2D(path); ctx.fill(shape); ctx.stroke(shape); };
  const detail = (path) => { ctx.strokeStyle = inlay; ctx.lineWidth = 1.2; ctx.stroke(new Path2D(path)); ctx.strokeStyle = ink; ctx.lineWidth = 1.6; };
  const dot = (x, y, r) => { ctx.beginPath(); ctx.arc(x, y, r, 0, Math.PI * 2); ctx.fill(); ctx.stroke(); };
  paint(LOOKS[piece]);
  paint(BASE);
  detail("M14 37 H34");
  if (piece === "n") detail("M21 16 L19 18 M25 17 Q32 20 32 29");
  if (piece === "b") { dot(24, 11, 2); detail("M24 17 L21 21"); }
  if (piece === "r") detail("M16 24 H32");
  if (piece === "q") { dot(11.5, 16.5, 2.3); dot(24, 13.5, 2.3); dot(36.5, 16.5, 2.3); detail("M17 29 H31"); }
  if (piece === "k") {
    paint("M22 9 H26 V12 H29 V15 H26 V20 H22 V15 H19 V12 H22 Z");
    detail("M18 29 H30");
  }
  return canvas;
}

export function fenSquares(fen) {
  const pieces = {};
  fen.split(" ")[0].split("/").forEach((rank, row) => {
    let file = 0;
    for (const symbol of rank) {
      if (symbol >= "1" && symbol <= "8") file += Number(symbol);
      else pieces[FILES[file++] + (8 - row)] = symbol;
    }
  });
  return pieces;
}

export function paintBoard(root, { fen, flipped, selected, legal = [], last, active = false, check = false }) {
  const existing = document.activeElement;
  const focusedSquare = root.contains(existing) ? existing.dataset.square : null;
  const pieces = fenSquares(fen);
  const fragment = document.createDocumentFragment();
  const options = new Set(selected ? legal.filter(move => move.startsWith(selected)).map(move => move.slice(2, 4)) : []);
  let first = true;
  for (let row = 0; row < 8; row++) {
    for (let col = 0; col < 8; col++) {
      const file = FILES[flipped ? 7 - col : col];
      const rank = flipped ? row + 1 : 8 - row;
      const square = file + rank;
      const item = active ? document.createElement("button") : document.createElement("div");
      if (active) {
        item.type = "button";
        item.dataset.action = "square";
        item.tabIndex = focusedSquare === square || (!focusedSquare && first) ? 0 : -1;
      }
      item.className = "square " + ((row + col) % 2 === 0 ? "light" : "dark");
      item.dataset.square = square;
      item.dataset.row = row;
      item.dataset.col = col;
      const piece = pieces[square];
      const color = piece ? piece === piece.toUpperCase() ? "white" : "black" : "";
      item.setAttribute("aria-label", piece ? square + " " + color + " " + PIECE_NAMES[piece.toLowerCase()] : square);
      if (last?.includes(square)) item.classList.add("last");
      if (selected === square) item.classList.add("selected");
      if (options.has(square)) item.classList.add(piece ? "capture" : "legal");
      if (check && piece === (fen.split(" ")[1] === "w" ? "K" : "k")) item.classList.add("checked");
      if (piece) item.append(pieceCanvas(piece));
      if (col === 0) item.append(coordinate("rank", rank));
      if (row === 7) item.append(coordinate("file", file));
      fragment.append(item);
      first = false;
    }
  }
  root.replaceChildren(fragment);
  if (focusedSquare && active) root.querySelector('[data-square="' + focusedSquare + '"]')?.focus();
}

function coordinate(name, value) {
  const el = document.createElement("span");
  el.className = "coord " + name;
  el.setAttribute("aria-hidden", "true");
  el.textContent = value;
  return el;
}
