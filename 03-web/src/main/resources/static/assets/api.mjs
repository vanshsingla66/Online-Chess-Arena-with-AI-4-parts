let csrf;

async function token() {
  const response = await fetch("/api/csrf", { cache: "no-store" });
  if (!response.ok) throw new Error("The server is unavailable.");
  return response.json();
}

export async function api(path, { method = "GET", data, form } = {}) {
  const options = { method, cache: "no-store", headers: {} };
  if (method !== "GET") {
    csrf ??= await token();
    options.headers[csrf.headerName] = csrf.token;
  }
  if (data !== undefined) {
    options.headers["Content-Type"] = "application/json";
    options.body = JSON.stringify(data);
  }
  if (form) options.body = form;

  const response = await fetch("/api" + path, options);
  if (!response.ok) {
    const payload = await response.json().catch(() => ({}));
    if (response.status === 403) csrf = undefined;
    throw new Error(payload.error || "The request could not be completed.");
  }
  if (path === "/login" || path === "/logout") csrf = undefined;
  return response.status === 204 ? null : response.json();
}

export class GameSocket {
  constructor(id, handlers) {
    this.id = id;
    this.handlers = handlers;
    this.retry = 300;
    this.closed = false;
    this.connect();
  }

  connect() {
    const url = new URL("/ws", location.href);
    url.protocol = location.protocol === "https:" ? "wss:" : "ws:";
    this.handlers.connection("Connecting");
    this.socket = new WebSocket(url, ["v12.stomp"]);
    this.buffer = "";
    this.socket.onopen = () => this.frame("CONNECT", { "accept-version": "1.2", host: location.host, "heart-beat": "0,0" });
    this.socket.onmessage = (event) => this.receive(String(event.data));
    this.socket.onclose = () => {
      this.connected = false;
      if (this.closed) return;
      this.handlers.connection("Reconnecting");
      this.timer = setTimeout(() => this.connect(), this.retry);
      this.retry = Math.min(5000, this.retry * 2);
    };
  }

  receive(data) {
    this.buffer += data;
    let delimiter = this.buffer.indexOf("\0");
    while (delimiter !== -1) {
      const message = this.buffer.slice(0, delimiter).trimStart();
      this.buffer = this.buffer.slice(delimiter + 1);
      this.handle(message);
      delimiter = this.buffer.indexOf("\0");
    }
  }

  handle(message) {
    const bodyStart = message.indexOf("\n\n");
    const head = message.slice(0, bodyStart === -1 ? undefined : bodyStart);
    const [command, ...headers] = head.split("\n");
    if (command === "CONNECTED") {
      this.connected = true;
      this.retry = 300;
      this.frame("SUBSCRIBE", { id: "game", destination: "/topic/games/" + this.id });
      this.frame("SUBSCRIBE", { id: "errors", destination: "/user/queue/errors" });
      this.handlers.connection("Live");
      this.handlers.sync();
    } else if (command === "MESSAGE") {
      try {
        const body = JSON.parse(message.slice(bodyStart + 2));
        if (headers.includes("subscription:errors")) this.handlers.error(body.error);
        else this.handlers.snapshot(body);
      } catch {
        this.handlers.sync();
      }
    } else if (command === "ERROR") {
      this.handlers.error("The live connection was interrupted.");
    }
  }

  frame(command, headers, body = "") {
    this.socket.send([command, ...Object.entries(headers).map(([key, value]) => key + ":" + value),
      "", body].join("\n") + "\0");
  }

  move(payload) {
    if (!this.connected || this.socket.readyState !== WebSocket.OPEN) return false;
    this.frame("SEND", { destination: "/app/games/" + this.id + "/move",
      "content-type": "application/json" }, JSON.stringify(payload));
    return true;
  }

  close() {
    this.closed = true;
    clearTimeout(this.timer);
    if (this.socket.readyState < WebSocket.CLOSING) this.socket.close();
  }
}
