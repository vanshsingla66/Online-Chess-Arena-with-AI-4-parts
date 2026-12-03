const MARGIN = { left: 30, right: 10, top: 10, bottom: 19 };
const bound = (n, min, max) => Math.min(max, Math.max(min, n));

export function scoreLabel(score) {
  if (!score) return "";
  if (score.mate === 0) return "Checkmate";
  if (score.mate != null) return (score.mate > 0 ? "White" : "Black") + " mate in " + Math.abs(score.mate);
  const value = score.centipawns / 100;
  return (value > 0 ? "+" : "") + value.toFixed(2);
}

export function drawChart(canvas, scores, cursor, onSeek, result) {
  const width = canvas.clientWidth;
  const height = canvas.clientHeight;
  if (!width || !height || !scores.length) return;
  const scale = window.devicePixelRatio || 1;
  canvas.width = width * scale;
  canvas.height = height * scale;
  const g = canvas.getContext("2d");
  g.scale(scale, scale);
  const span = width - MARGIN.left - MARGIN.right;
  const left = MARGIN.left;
  const range = height - MARGIN.top - MARGIN.bottom;
  const x = (i) => left + i / Math.max(1, scores.length - 1) * span;
  const y = (value) => MARGIN.top + (8 - value) / 16 * range;
  const chartValue = (score) => {
    if (score.mate === 0) return result === "WHITE_WIN" ? 8 : -8;
    return score.mate == null ? bound(score.centipawns / 100, -8, 8) : Math.sign(score.mate) * 8;
  };

  g.font = "11px system-ui";
  g.fillStyle = "#b0b8a7";
  for (const level of [8, 0, -8]) {
    g.strokeStyle = level === 0 ? "#626c59" : "#343f30";
    g.beginPath();
    g.moveTo(left, y(level));
    g.lineTo(width - MARGIN.right, y(level));
    g.stroke();
    g.fillText(level > 0 ? "+" + level : String(level), 4, y(level) + 3);
  }
  g.fillText("Start", left, height - 3);
  const last = String(Math.ceil((scores.length - 1) / 2));
  g.fillText(last, width - MARGIN.right - g.measureText(last).width, height - 3);

  const fill = g.createLinearGradient(0, MARGIN.top, 0, height - MARGIN.bottom);
  fill.addColorStop(0, "#a6ca5d68");
  fill.addColorStop(0.5, "#a6ca5d0a");
  fill.addColorStop(1, "#a6ca5d55");
  const trace = () => scores.forEach((score, index) => g.lineTo(x(index), y(chartValue(score))));
  g.beginPath();
  g.moveTo(left, y(0));
  trace();
  g.lineTo(x(scores.length - 1), y(0));
  g.closePath();
  g.fillStyle = fill;
  g.fill();

  g.beginPath();
  g.moveTo(left, y(chartValue(scores[0])));
  trace();
  g.lineWidth = 2;
  g.strokeStyle = "#c6e785";
  g.stroke();

  const position = bound(cursor, 0, scores.length - 1);
  g.fillStyle = "#e5ffb2";
  g.beginPath();
  g.arc(x(position), y(chartValue(scores[position])), 4, 0, Math.PI * 2);
  g.fill();
  canvas.setAttribute("aria-label", "Evaluation after ply " + position + ": " + scoreLabel(scores[position]));
  canvas.onclick = (event) => {
    const clicked = event.clientX - canvas.getBoundingClientRect().left;
    onSeek(bound(Math.round((clicked - left) / span * (scores.length - 1)), 0, scores.length - 1));
  };
}
