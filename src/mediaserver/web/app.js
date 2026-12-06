"use strict";

const TOKEN = document.querySelector('meta[name="api-token"]').content;
const $ = (id) => document.getElementById(id);
const POLL_MS = 2000;

let state = null;
let showFixSteps = false;
let showFirewallSteps = false;
let updateNote = "";  // what the last "Check now" said, until the next check
let view = "home";    // "home" or "settings"
const lastRendered = {};

// -- helpers ---------------------------------------------------------------

// Segoe Fluent Icons (Windows 11) / Segoe MDL2 Assets (Windows 10) code points.
const GLYPHS = {
  folder: 0xE8B7, open: 0xE838, remove: 0xE711, video: 0xE714, pause: 0xE769,
  warning: 0xE7BA, error: 0xE783, tv: 0xE7F4, wifi: 0xE701, empty: 0xE946, info: 0xE946,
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
  renderUpdates();
  renderFooter();
}

function banner(kind, text, ...extra) {
  const critical = kind === "danger";
  const info = kind === "info";
  return el("div", { class: critical ? "infobar critical" : info ? "infobar info" : "infobar",
                     role: critical ? "alert" : "status" },
    glyph(critical ? "error" : info ? "info" : "warning"),
    el("div", { class: "infobar-body" }, el("div", { class: "infobar-row" }, el("span", {}, text), ...extra)));
}

function renderBanners() {
  const s = state;
  const net = s.network || {};
  const update = s.update && s.update.available;
  if (!changed("banners", [s.error, s.warning, s.running, net, showFixSteps, showFirewallSteps, update])) return;
  const box = $("banners");
  box.replaceChildren();
  if (s.error) box.append(banner("danger", s.error));
  if (s.warning) box.append(banner("", s.warning));
  if (net.firewall_blocked) {
    const blocked = banner("danger",
      "Windows Firewall is blocking your TV.",
      el("button", { class: "btn", onclick: () => { showFirewallSteps = !showFirewallSteps; renderBanners(); } },
        showFirewallSteps ? "Hide steps" : "How to fix"));
    if (showFirewallSteps) {
      blocked.lastChild.append(el("ol", {},
        el("li", {}, el("button", { class: "btn", onclick: () => api("POST", "/api/open-firewall-settings") },
          "Open firewall settings")),
        el("li", {}, "Click “Change settings”."),
        el("li", {}, "Find “homemediaserver.exe”, tick Private, then click OK."),
        el("li", {}, "Come back here. This goes away within a few seconds. ",
          el("button", { class: "btn", onclick: () => api("POST", "/api/refresh-network") }, "Check again")),
      ));
    }
    box.append(blocked);
  }
  if (s.running && "ip" in net && !net.ip) {
    box.append(banner("", "This laptop isn't connected to a network."));
  }
  if (net.public) {
    const name = net.network || "your Wi-Fi";
    const warning = banner("",
      `\u201c${name}\u201d is a Public network, so your TV may not find this laptop.`,
      el("button", { class: "btn", onclick: () => { showFixSteps = !showFixSteps; renderBanners(); } },
        showFixSteps ? "Hide steps" : "How to fix"));
    if (showFixSteps) {
      warning.lastChild.append(el("ol", {},
        el("li", {}, el("button", { class: "btn", onclick: () => api("POST", "/api/open-network-settings") },
          "Open Wi-Fi settings")),
        el("li", {}, `Click \u201c${name} properties\u201d.`),
        el("li", {}, "Under \u201cNetwork profile type\u201d, choose Private."),
        el("li", {}, "Come back here. This goes away within a few seconds. ",
          el("button", { class: "btn", onclick: () => api("POST", "/api/refresh-network") }, "Check again")),
      ));
    }
    box.append(warning);
  }
  if (update) {
    box.append(banner("info", `Version ${update.version} is available.`,
      el("button", { class: "btn accent", onclick: downloadUpdate }, "Download")));
  }
}

// "30 minutes", "1 hour", "2 hours"
function idleLabel(minutes) {
  if (minutes % 60) return `${minutes} minutes`;
  return minutes === 60 ? "1 hour" : `${minutes / 60} hours`;
}

function renderStatus() {
  const s = state;
  const ip = (s.network || {}).ip;
  const idle = s.idle || {};
  if (!changed("status", [s.running, s.error, s.name, ip, s.port, idle])) return;
  const idleNote = $("status-idle");
  const stopsAt = s.running && idle.stops_at
    ? new Date(idle.stops_at * 1000).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" }) : null;
  idleNote.textContent = stopsAt ? `Turns off at ${stopsAt} if nothing plays` : "";
  idleNote.hidden = !stopsAt;
  const iconBox = $("status-icon");
  const toggle = $("sharing-toggle");
  $("sharing-toggle-label").hidden = false;
  toggle.checked = s.running;
  const address = $("status-address");
  if (s.running) {
    iconBox.className = "hero-icon on";
    $("status-title").textContent = "Sharing with your TV";
    $("status-hint").textContent = `Shows on your TV as \u201c${s.name}\u201d`;
    address.replaceChildren(glyph("wifi"), `${ip || "No network"} · port ${s.port}`);
    address.hidden = false;
  } else if (s.error) {
    iconBox.className = "hero-icon bad";
    $("status-title").textContent = "Couldn't start sharing";
    $("status-hint").textContent = "See the message above, then try again";
    address.hidden = true;
  } else {
    iconBox.className = "hero-icon";
    $("status-title").textContent = "Sharing is off";
    $("status-hint").textContent = idle.stopped_after
      ? `Turned off after ${idleLabel(idle.stopped_after)} with nothing playing`
      : "Turn on to watch this laptop's videos on your TV";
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
        el("div", { class: "row-title" }, "Nothing playing"),
        el("div", { class: "row-desc" }, "Start a video from VLC, Nova or Kodi on your TV")),
      el("button", { class: "btn", "data-opens-help": true }, "How to watch")));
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
          `${s.device} · ${s.player}${s.active ? "" : " · Paused"}`),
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
  const idleChoice = $("stop-when-idle");
  if (document.activeElement !== idleChoice) idleChoice.value = String(st.stop_when_idle_minutes);
  for (const node of document.querySelectorAll(".device-name")) node.textContent = state.name;
}

function renderUpdates() {
  const u = state.update;
  $("updates-title").hidden = $("updates-group").hidden = !u;
  $("open-settings").classList.toggle("has-update", Boolean(u && u.available));
  if (!u || !changed("updates", [u, updateNote, state.version])) return;
  const action = $("update-action");
  if (u.available) {
    $("update-title").textContent = `Version ${u.available.version} is available`;
    $("update-desc").textContent = `You have ${state.version}. Your settings are kept`;
    action.textContent = "Download";
    action.className = "btn accent";
    action.disabled = false;
  } else {
    $("update-title").textContent = `Version ${state.version}`;
    $("update-desc").textContent = u.checking ? "Checking\u2026"
      : updateNote || (u.up_to_date ? "You have the newest version" : "Not checked yet");
    action.textContent = u.checking ? "Checking…" : "Check now";
    action.className = "btn";
    action.disabled = u.checking;
  }
  $("check-for-updates").checked = u.auto;
}

function renderFooter() {
  const s = state;
  const ip = (s.network || {}).ip;
  const parts = [];
  if (s.running && ip) parts.push(`Media address http://${ip}:${s.port}/`);
  if (s.keeping_awake) parts.push("Keeping this laptop awake");
  $("footer").textContent = parts.join(" \u00b7 ");
  $("footer").hidden = !parts.length;
}

// -- window size -----------------------------------------------------------

// Fit the window's height to the page, plus a little room: when it opens, and
// again when the content grows or shrinks, until the person resizes it themselves.
const FIT_ROOM = 16;
const fit = { done: false, userResized: false, lastAt: 0, target: 0, tries: 0 };

// The page's height if the taller of the two views were showing, so switching
// between Home and Settings doesn't resize the window.
function contentHeight() {
  const views = [$("home-view"), $("settings-view")];
  const shown = views.find((v) => !v.classList.contains("behind"));
  const tallest = Math.max(...views.map((v) => v.getBoundingClientRect().height));
  return document.querySelector("main.app").getBoundingClientRect().height
    - shown.getBoundingClientRect().height + tallest;
}

function fitWindow() {
  if (!state || !state.has_window || fit.userResized || document.hidden || !window.innerHeight) return;
  const target = Math.ceil(contentHeight()) + FIT_ROOM;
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

function showView(next, focus = true) {
  view = next;
  const home = next === "home";
  for (const [id, shown] of [["home-view", home], ["settings-view", !home]]) {
    $(id).classList.toggle("behind", !shown);
    $(id).inert = !shown;
  }
  $("back").hidden = home;
  $("open-help").hidden = !home;
  $("open-settings").hidden = !home;
  $("page-title").textContent = home ? "Home Media Server" : "Settings";
  window.scrollTo(0, 0);
  if (focus) (home ? $("open-settings") : $("back")).focus();
}

$("open-settings").addEventListener("click", () => showView("settings"));
$("back").addEventListener("click", () => showView("home"));
document.addEventListener("keydown", (event) => {
  if (event.key === "Escape" && view === "settings" && !$("help-dialog").open
      && document.activeElement !== nameInput) showView("home");
});

// "How to watch" opens as a dialog over the page, so the window keeps its size.
function openHelp() {
  const dialog = $("help-dialog");
  if (!dialog.open) dialog.showModal();
}

document.addEventListener("click", (event) => {
  if (event.target.closest("[data-opens-help]")) openHelp();
});
$("help-close").addEventListener("click", () => $("help-dialog").close());
$("help-dialog").addEventListener("click", (event) => {
  if (event.target === event.currentTarget) event.currentTarget.close();  // a click on the dimmed area
});

$("open-source").addEventListener("click", () => api("POST", "/api/open-source").catch(() => {}));

async function downloadUpdate() {
  try {
    await api("POST", "/api/open-update");
  } catch (e) {
    updateNote = e.message;
    render();
  }
}

$("update-action").addEventListener("click", async () => {
  const u = state && state.update;
  if (!u) return;
  if (u.available) return downloadUpdate();
  updateNote = "";
  u.checking = true;
  renderUpdates();
  try {
    state = await api("POST", "/api/check-updates");
    updateNote = state.update.available ? "" : "You have the newest version";
  } catch (e) {
    updateNote = e.message;
    u.checking = false;
  }
  render();
});

$("stop-when-idle").addEventListener("change", (event) =>
  saveSettings({ stop_when_idle_minutes: Number(event.target.value) }));

$("check-for-updates").addEventListener("change", (event) => saveSettings({ check_for_updates: event.target.checked }));

document.addEventListener("visibilitychange", () => { if (!document.hidden) refresh(); });
showView(location.hash === "#settings" ? "settings" : "home", false);
if (location.hash === "#help") openHelp();
refresh();
setInterval(refresh, POLL_MS);
