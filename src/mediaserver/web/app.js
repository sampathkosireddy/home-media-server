"use strict";

const TOKEN = document.querySelector('meta[name="api-token"]').content;
const $ = (id) => document.getElementById(id);
const POLL_MS = 2000;

let state = null;
let showFixSteps = false;
let showFirewallSteps = false;
const lastRendered = {};

// -- helpers ---------------------------------------------------------------

// Segoe Fluent Icons (Windows 11) / Segoe MDL2 Assets (Windows 10) code points.
const GLYPHS = {
  folder: 0xE8B7, open: 0xE838, remove: 0xE711, video: 0xE714, pause: 0xE769,
  warning: 0xE7BA, error: 0xE783, tv: 0xE7F4, wifi: 0xE701, empty: 0xE946,
};

function glyph(name, extraClass = "") {
  const node = document.createElement("span");
  node.className = `glyph ${extraClass}`.trim();
  node.setAttribute("aria-hidden", "true");
  node.textContent = String.fromCodePoint(GLYPHS[name]);
  return node;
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
  const critical = kind === "danger";
  return el("div", { class: critical ? "infobar critical" : "infobar", role: critical ? "alert" : "status" },
    glyph(critical ? "error" : "warning"),
    el("div", { class: "infobar-body" }, el("div", { class: "infobar-row" }, el("span", {}, text), ...extra)));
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
      blocked.lastChild.append(el("ol", {},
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
      warning.lastChild.append(el("ol", {},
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
  const iconBox = $("status-icon");
  const toggle = $("sharing-toggle");
  $("sharing-toggle-label").hidden = false;
  toggle.checked = s.running;
  const address = $("status-address");
  if (s.running) {
    iconBox.className = "hero-icon on";
    $("status-title").textContent = "Sharing with your TV";
    $("status-hint").textContent =
      `On your TV, find “${s.name}” under Local network in VLC, or Network in Nova.`;
    address.replaceChildren(glyph("wifi"), `${ip || "No network"} · port ${s.port}`);
    address.hidden = false;
  } else if (s.error) {
    iconBox.className = "hero-icon bad";
    $("status-title").textContent = "Couldn't start sharing";
    $("status-hint").textContent = "See the message above, then turn sharing on to try again.";
    address.hidden = true;
  } else {
    iconBox.className = "hero-icon";
    $("status-title").textContent = "Sharing is off";
    $("status-hint").textContent = "Your TV can't see this laptop until you turn sharing on.";
    address.hidden = true;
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
  $("folder-list").replaceChildren(...folders.map((f) => el("div", { class: "card row" },
    glyph("folder", "row-icon"),
    el("div", { class: "row-text" },
      el("div", { class: "row-title ellipsis" }, f.name),
      el("div", { class: "row-desc ellipsis", title: f.path }, f.path)),
    el("span", { class: f.exists ? "row-meta" : "row-meta bad" }, fileCountLabel(f)),
    el("div", { class: "actions" },
      el("button", {
        class: "btn subtle", title: "Open in File Explorer",
        "aria-label": `Open ${f.name} in File Explorer`,
        onclick: () => api("POST", "/api/open-folder", { path: f.path }).catch((e) => showError("folder-error", e.message)),
      }, glyph("open")),
      el("button", {
        class: "btn subtle", title: "Stop sharing this folder",
        "aria-label": `Stop sharing ${f.name}`,
        onclick: () => removeFolder(f.path),
      }, glyph("remove"))),
  )));
}

function renderStreams() {
  const streams = state.streams;
  if (!changed("streams", streams)) return;
  const list = $("stream-list");
  if (!streams.length) {
    list.replaceChildren(el("div", { class: "card row empty" },
      glyph("tv", "row-icon"),
      el("div", { class: "row-text" },
        el("div", { class: "row-title" }, "Nothing is playing right now"),
        el("div", { class: "row-desc" }, "Anything your TV plays from this laptop shows up here"))));
    return;
  }
  list.replaceChildren(...streams.map((s) => {
    const pct = Math.round(s.progress * 100);
    const progress = el("div", { class: "progress" }, el("div", {}));
    progress.firstChild.style.width = `${pct}%`;
    return el("div", { class: s.active ? "card row" : "card row paused" },
      glyph(s.active ? "video" : "pause", "row-icon"),
      el("div", { class: "row-text" },
        el("div", { class: "row-title ellipsis", title: s.file }, s.file),
        el("div", { class: "row-desc ellipsis" },
          `${s.device} · ${s.player}${s.active ? "" : " · paused or stopped"}`),
        progress),
      el("span", { class: "row-meta", title: "Roughly how far into the file" }, `${pct}%`));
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
  if (s.running && ip) parts.push(`Media address http://${ip}:${s.port}/`);
  if (s.keeping_awake) parts.push("Keeping this laptop awake");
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

$("sharing-toggle").addEventListener("change", async (event) => {
  if (!state) return;
  const toggle = event.target;
  toggle.disabled = true;
  try {
    state = await api("POST", "/api/server", { action: toggle.checked ? "start" : "stop" });
    lastRendered.status = null;
    render();
  } catch (e) {
    toggle.checked = state.running;
    showError("folder-error", e.message);
  } finally {
    toggle.disabled = false;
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
