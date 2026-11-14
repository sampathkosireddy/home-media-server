"use strict";

const TOKEN = document.querySelector('meta[name="api-token"]').content;
const $ = (id) => document.getElementById(id);
const POLL_MS = 2000;

let state = null;
let showFixSteps = false;
let showFirewallSteps = false;
const lastRendered = {};

// -- helpers ---------------------------------------------------------------

const ICONS = {
  folder: '<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>',
  x: '<path d="M18 6 6 18M6 6l12 12"/>',
  play: '<path d="M7 4v16l13-8z"/>',
  alert: '<path d="M12 9v4M12 17h.01M10.3 3.9 1.8 18a2 2 0 0 0 1.7 3h17a2 2 0 0 0 1.7-3L13.7 3.9a2 2 0 0 0-3.4 0z"/>',
  open: '<path d="M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5"/>',
};

function icon(name, extraClass = "") {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("class", `icon ${extraClass}`.trim());
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("aria-hidden", "true");
  svg.innerHTML = ICONS[name];
  return svg;
}

// Builds DOM nodes; strings become text nodes, so file names can't inject HTML.
function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props)) {
    if (key === "class") node.className = value;
    else if (key.startsWith("on")) node.addEventListener(key.slice(2), value);
    else if (value === true) node.setAttribute(key, "");
    else if (value !== false && value != null) node.setAttribute(key, value);
  }
  for (const child of children.flat()) {
    if (child != null && child !== false) node.append(child);
  }
  return node;
}

async function api(method, path, body) {
  const res = await fetch(path, {
    method,
    headers: { "X-Api-Token": TOKEN, "Content-Type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  let data = null;
  try { data = await res.json(); } catch { /* empty body */ }
  if (!res.ok) throw new Error((data && data.error) || `Something went wrong (${res.status}).`);
  return data;
}

function showError(id, message) {
  const node = $(id);
  node.textContent = message || "";
  node.hidden = !message;
}

// Skip re-rendering a section when its data hasn't changed, so buttons keep hover/focus.
function changed(section, value) {
  const key = JSON.stringify(value);
  if (lastRendered[section] === key) return false;
  lastRendered[section] = key;
  return true;
}

// -- rendering -------------------------------------------------------------

function render() {
  renderBanners();
  renderStatus();
  renderFolders();
  renderStreams();
  renderSettings();
  renderFooter();
}

function banner(kind, text, ...extra) {
  return el("div", { class: `banner ${kind}` },
    el("div", { class: "banner-row" }, icon("alert"), el("span", {}, text), ...extra));
}

function renderBanners() {
  const s = state;
  const net = s.network || {};
  if (!changed("banners", [s.error, s.warning, s.running, net, showFixSteps, showFirewallSteps])) return;
  const box = $("banners");
  box.replaceChildren();
  if (s.error) box.append(banner("danger", s.error));
  if (s.warning) box.append(banner("", s.warning));
  if (net.firewall_blocked) {
    const blocked = banner("danger",
      "Windows Firewall is blocking Home Media Server, so your TV can't connect.",
      el("button", { class: "btn", onclick: () => { showFirewallSteps = !showFirewallSteps; renderBanners(); } },
        showFirewallSteps ? "Hide steps" : "How to fix"));
    if (showFirewallSteps) {
      blocked.append(el("ol", {},
        el("li", {}, el("button", { class: "btn", onclick: () => api("POST", "/api/open-firewall-settings") },
          "Open firewall settings")),
        el("li", {}, "Click “Change settings”."),
        el("li", {}, "Find “homemediaserver.exe” in the list and tick its Private box, then click OK."),
        el("li", {}, "Come back here. This message goes away within a few seconds. ",
          el("button", { class: "btn", onclick: () => api("POST", "/api/refresh-network") }, "Check again")),
      ));
    }
    box.append(blocked);
  }
  if (s.running && "ip" in net && !net.ip) {
    box.append(banner("", "This laptop isn't connected to a network, so your TV can't reach it."));
  }
  if (net.public) {
    const name = net.network || "your Wi-Fi";
    const warning = banner("",
      `Your Wi-Fi (${name}) is set to Public, so Windows may block your TV from finding this laptop.`,
      el("button", { class: "btn", onclick: () => { showFixSteps = !showFixSteps; renderBanners(); } },
        showFixSteps ? "Hide steps" : "How to fix"));
    if (showFixSteps) {
      warning.append(el("ol", {},
        el("li", {}, el("button", { class: "btn", onclick: () => api("POST", "/api/open-network-settings") },
          "Open Wi-Fi settings")),
        el("li", {}, `Click \u201c${name} properties\u201d.`),
        el("li", {}, "Under \u201cNetwork profile type\u201d, choose Private."),
        el("li", {}, "Come back here. This message goes away within a few seconds. ",
          el("button", { class: "btn", onclick: () => api("POST", "/api/refresh-network") }, "Check again")),
      ));
    }
    box.append(warning);
  }
}

function renderStatus() {
  const s = state;
  const ip = (s.network || {}).ip;
  if (!changed("status", [s.running, s.error, s.name, ip, s.port])) return;
  const dot = $("status-dot");
  const button = $("toggle-server");
  button.hidden = false;
  if (s.running) {
    dot.className = "dot on";
    $("status-title").textContent = "Running";
    $("status-hint").textContent =
      `On your TV, find \u201c${s.name}\u201d under Local network in VLC, or Network in Nova.`;
    $("status-address").textContent = ip ? `${ip} \u00b7 port ${s.port}` : "";
    button.textContent = "Stop";
  } else if (s.error) {
    dot.className = "dot bad";
    $("status-title").textContent = "Couldn't start sharing";
    $("status-hint").textContent = "See the message above.";
    $("status-address").textContent = "";
    button.textContent = "Try again";
  } else {
    dot.className = "dot";
    $("status-title").textContent = "Stopped";
    $("status-hint").textContent = "Your TV can't see this laptop until you start sharing.";
    $("status-address").textContent = "";
    button.textContent = "Start";
  }
}

function fileCountLabel(folder) {
  if (!folder.exists) return "Folder not found";
  if (folder.files == null) return "Counting\u2026";
  return `${folder.files.toLocaleString()} ${folder.files === 1 ? "file" : "files"}`;
}

function renderFolders() {
  const folders = state.folders;
  if (!changed("folders", folders)) return;
  const list = $("folder-list");
  if (!folders.length) {
    list.replaceChildren(el("li", { class: "empty" }, "Add a folder to share it with your TV."));
    return;
  }
  list.replaceChildren(...folders.map((f) => el("li", {},
    icon("folder", "lead"),
    el("div", { class: "grow" },
      el("div", { class: "row-title ellipsis" }, f.name),
      el("div", { class: "muted small ellipsis", title: f.path }, f.path)),
    el("span", { class: f.exists ? "count" : "count bad" }, fileCountLabel(f)),
    el("button", {
      class: "btn ghost icon-only", title: "Open in File Explorer",
      "aria-label": `Open ${f.name} in File Explorer`,
      onclick: () => api("POST", "/api/open-folder", { path: f.path }).catch((e) => showError("folder-error", e.message)),
    }, icon("open")),
    el("button", {
      class: "btn ghost icon-only", title: "Stop sharing this folder",
      "aria-label": `Stop sharing ${f.name}`,
      onclick: () => removeFolder(f.path),
    }, icon("x")),
  )));
}

function renderStreams() {
  const streams = state.streams;
  if (!changed("streams", streams)) return;
  const list = $("stream-list");
  if (!streams.length) {
    list.replaceChildren(el("li", { class: "empty" }, "Nothing is playing right now."));
    return;
  }
  list.replaceChildren(...streams.map((s) => {
    const pct = Math.round(s.progress * 100);
    const progress = el("div", { class: "progress" }, el("div", {}));
    progress.firstChild.style.width = `${pct}%`;
    return el("li", { class: s.active ? "" : "paused" },
      icon("play", "lead"),
      el("div", { class: "grow" },
        el("div", { class: "row-title ellipsis", title: s.file }, s.file),
        el("div", { class: "muted small ellipsis" },
          `${s.device} \u00b7 ${s.player}${s.active ? "" : " \u00b7 paused or stopped"}`),
        progress),
      el("span", { class: "count", title: "Roughly how far into the file" }, `~${pct}%`));
  }));
}

function renderSettings() {
  const st = state.settings;
  const name = $("friendly-name");
  if (document.activeElement !== name) name.value = st.friendly_name;
  $("keep-awake").checked = st.keep_awake;
  $("start-with-windows").checked = st.start_with_windows;
  $("close-to-tray").checked = st.close_to_tray;
}

function renderFooter() {
  const s = state;
  const ip = (s.network || {}).ip;
  const parts = [`Home Media Server ${s.version}`];
  if (s.running && ip) parts.push(`media address http://${ip}:${s.port}/`);
  if (s.keeping_awake) parts.push("keeping this laptop awake");
  $("footer").textContent = parts.join(" \u00b7 ");
}

// -- window size -----------------------------------------------------------

// Fit the window's height to the page, plus a little room: when it opens, and
// again when the content grows or shrinks, until the person resizes it themselves.
const FIT_ROOM = 16;
const fit = { done: false, userResized: false, lastAt: 0, target: 0, tries: 0 };

function fitWindow() {
  if (!state || !state.has_window || fit.userResized || document.hidden || !window.innerHeight) return;
  const target = Math.ceil(document.querySelector("main.app").getBoundingClientRect().height) + FIT_ROOM;
  const off = Math.abs(target - window.innerHeight) > 2;
  if (target === fit.target) {
    // Same content: only retry if an earlier fit didn't land (at most a few times).
    if (!off || fit.tries >= 2) return;
    fit.tries += 1;
  } else {
    fit.tries = 0;
  }
  fit.target = target;
  const first = !fit.done;
  fit.done = true;
  if (!off) return;
  fit.lastAt = Date.now();
  api("POST", "/api/fit-window", { content: target, viewport: window.innerHeight, center: first })
    .catch(() => { /* sizing is best effort */ });
}

// Decide once a resize has settled: moving to a screen with another scale
// briefly changes the size before the app puts it back, and our own fits also
// fire this. Ignore resizes while hidden or minimized.
let resizeTimer = 0;
window.addEventListener("resize", () => {
  clearTimeout(resizeTimer);
  resizeTimer = setTimeout(() => {
    if (!fit.done || document.hidden || !window.innerHeight || Date.now() - fit.lastAt < 1500) return;
    if (Math.abs(window.innerHeight - fit.target) > 2) fit.userResized = true;
  }, 700);
});

// -- actions ---------------------------------------------------------------

async function refresh() {
  try {
    state = await api("GET", "/api/status");
    render();
    fitWindow();
  } catch (e) {
    lastRendered.banners = null;
    $("banners").replaceChildren(banner("danger", "Lost contact with the app. Is it still running?"));
  }
}

async function addFolder(path) {
  try {
    state = await api("POST", "/api/folders", { path });
    showError("folder-error", "");
    render();
    return true;
  } catch (e) {
    showError("folder-error", e.message);
    return false;
  }
}

async function removeFolder(path) {
  try {
    state = await api("DELETE", "/api/folders", { path });
    render();
  } catch (e) {
    showError("folder-error", e.message);
  }
}

async function saveSettings(changes) {
  try {
    state = await api("POST", "/api/settings", changes);
    showError("settings-error", "");
    render();
    return true;
  } catch (e) {
    showError("settings-error", e.message);
    if (state) renderSettings();
    return false;
  }
}

$("toggle-server").addEventListener("click", async () => {
  if (!state) return;
  try {
    state = await api("POST", "/api/server", { action: state.running ? "stop" : "start" });
    render();
  } catch (e) {
    showError("folder-error", e.message);
  }
});

$("add-folder").addEventListener("click", async () => {
  showError("folder-error", "");
  if (state && state.has_window) {
    try {
      const { path } = await api("POST", "/api/pick-folder");
      if (path) await addFolder(path);
    } catch (e) {
      showError("folder-error", e.message);
    }
  } else {
    $("add-form").hidden = false;
    $("folder-path").focus();
  }
});

$("add-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  const path = $("folder-path").value.trim();
  if (!path) {
    showError("folder-error", "Enter a folder path, like D:\\Movies.");
    return;
  }
  if (await addFolder(path)) {
    $("folder-path").value = "";
    $("add-form").hidden = true;
  }
});

$("folder-path").addEventListener("input", () => showError("folder-error", ""));

$("cancel-add").addEventListener("click", () => {
  $("add-form").hidden = true;
  $("folder-path").value = "";
  showError("folder-error", "");
});

const nameInput = $("friendly-name");
nameInput.addEventListener("keydown", (event) => {
  if (event.key === "Enter") nameInput.blur();
  if (event.key === "Escape") { nameInput.value = state.settings.friendly_name; nameInput.blur(); }
});
nameInput.addEventListener("input", () => showError("settings-error", ""));
nameInput.addEventListener("change", async () => {
  const value = nameInput.value.trim();
  if (!value) {
    showError("settings-error", "Enter a name for your TV to show.");
    nameInput.value = state.settings.friendly_name;
    return;
  }
  if (value === state.settings.friendly_name) return;
  if (await saveSettings({ friendly_name: value })) {
    const saved = $("name-saved");
    saved.hidden = false;
    setTimeout(() => { saved.hidden = true; }, 1800);
  }
});

for (const [id, key] of [["keep-awake", "keep_awake"], ["start-with-windows", "start_with_windows"],
                         ["close-to-tray", "close_to_tray"]]) {
  $(id).addEventListener("change", (event) => saveSettings({ [key]: event.target.checked }));
}

document.addEventListener("visibilitychange", () => { if (!document.hidden) refresh(); });
refresh();
setInterval(refresh, POLL_MS);
