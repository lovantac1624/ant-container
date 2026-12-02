"use strict";

const loginSection = document.getElementById("login");
const appSection = document.getElementById("app");
const logoutButton = document.getElementById("logout");
const loginForm = document.getElementById("login-form");
const loginKey = document.getElementById("login-key");
const loginError = document.getElementById("login-error");
const createForm = document.getElementById("create-form");
const createRegions = document.getElementById("create-regions");
const createFloating = document.getElementById("create-floating");
const createSlots = document.getElementById("create-slots");

createFloating.addEventListener("change", () => {
  createRegions.disabled = createFloating.checked;
  createRegions.required = !createFloating.checked;
  createSlots.disabled = !createFloating.checked;
});

// machinesText is how a key's machines read everywhere in admin:
// the bound list, or the floating summary with its live holds.
function machinesText(entry) {
  if (entry.floating) {
    const held = entry.assigned?.length ? ` · đang giữ máy ${entry.assigned.join(", ")}` : "";
    return `Bất kỳ · tối đa ${entry.slots ?? 1} máy${held}`;
  }
  return (entry.regions ?? [entry.region]).join(", ");
}
const createDays = document.getElementById("create-days");
const createUnit = document.getElementById("create-unit");
const createNote = document.getElementById("create-note");
const createMetered = document.getElementById("create-metered");
const createWindowStart = document.getElementById("create-window-start");
const createWindowEnd = document.getElementById("create-window-end");

// fmtClock renders minutes-of-day as HH:MM for window displays.
function fmtClock(minutes) {
  const hh = String(Math.floor(minutes / 60)).padStart(2, "0");
  const mm = String(minutes % 60).padStart(2, "0");
  return `${hh}:${mm}`;
}

function timeToMinutes(value) {
  const match = /^(\d{1,2}):(\d{2})$/.exec(value ?? "");
  return match ? Number(match[1]) * 60 + Number(match[2]) : null;
}
const createError = document.getElementById("create-error");
const createdBox = document.getElementById("created");
const createdKey = document.getElementById("created-key");
const createdInfo = document.getElementById("created-info");
const copyKey = document.getElementById("copy-key");
const keysBody = document.getElementById("keys-body");
const keysEmpty = document.getElementById("keys-empty");
const regionsList = document.getElementById("regions-list");
const regionViewer = document.getElementById("region-viewer");
const regionViewerTitle = document.getElementById("region-viewer-title");
const regionViewerFrame = document.getElementById("region-viewer-frame");
document.getElementById("region-viewer-close").addEventListener("click", closeRegionViewer);
regionViewer.addEventListener("click", (event) => {
  if (event.target === regionViewer) closeRegionViewer();
});
document.addEventListener("keydown", (event) => {
  if (event.key === "Escape" && !regionViewer.hidden) closeRegionViewer();
});

// openRegionViewer shows one region's live virtual display right in
// the board: the control page embedded with the region's own room
// code, exactly like a buyer hub tile. The viewer lives outside the
// tile grid, so board refreshes never unload it.
function openRegionViewer(region, hostOnline) {
  regionViewerTitle.textContent = `Máy ${region.region}${region.name ? ` — ${region.name}` : ""}`;
  regionViewer.hidden = false;
  // An off region gets the same remote-open command as Mở máy; the
  // embedded page waits for the region to come up on its own.
  if (region.state === "off" && hostOnline) regionCommand(region.region, "open");
  regionViewerFrame.src = `/#code=${encodeURIComponent(region.code)}&embed=1`;
}

function closeRegionViewer() {
  regionViewerFrame.src = "about:blank";
  regionViewer.hidden = true;
}
const overviewEl = document.getElementById("overview");
const usageList = document.getElementById("usage-list");
const usageEmpty = document.getElementById("usage-empty");
const usageMore = document.getElementById("usage-more");
const usageCount = document.getElementById("usage-count");
const tabButtons = document.querySelectorAll(".tab");
const tabManage = document.getElementById("tab-manage");
const tabRegions = document.getElementById("tab-regions");
const tabUsage = document.getElementById("tab-usage");
const exportButton = document.getElementById("export-keys");

const STATUS_LABEL = { active: "Đang hiệu lực", expired: "Hết hạn", revoked: "Đã thu hồi", exhausted: "Hết giờ chơi" };

// fmtDuration renders a play-time span (ms) compactly for metered keys.
function fmtDuration(ms) {
  const minutes = Math.round((ms ?? 0) / 60000);
  if (minutes < 60) return `${minutes} phút`;
  const hours = Math.floor(minutes / 60);
  return minutes % 60 ? `${hours} giờ ${minutes % 60} phút` : `${hours} giờ`;
}
let publisherKey = "";
try { publisherKey = localStorage.getItem("ant-admin-key") ?? ""; } catch { /* storage unavailable */ }

async function api(path, options = {}) {
  const response = await fetch(path, {
    ...options,
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${publisherKey}`, ...(options.headers ?? {}) },
  });
  if (response.status === 401) {
    showLogin("Khóa tạo phiên không đúng.");
    throw new Error("unauthorized");
  }
  if (!response.ok) throw new Error((await response.text()).trim() || `HTTP ${response.status}`);
  return response.json();
}

function showLogin(message = "") {
  loginSection.hidden = false;
  appSection.hidden = true;
  logoutButton.hidden = true;
  loginError.textContent = message;
}

function showApp() {
  loginSection.hidden = true;
  appSection.hidden = false;
  logoutButton.hidden = false;
}

function fmtTime(ms) {
  return ms ? new Date(ms).toLocaleString("vi-VN") : "—";
}

function durationPayload(unit, amount) {
  if (unit === "minutes") return { minutes: amount };
  if (unit === "hours") return { hours: amount };
  return { days: amount };
}

function describeUsage(entry) {
  switch (entry.event) {
    case "claim": return `Key ${entry.key} vào máy ${entry.region}`;
    case "open": return `Key ${entry.key} bấm mở máy ${entry.region} từ web`;
    case "admin_open": return `Quản trị mở máy ${entry.region} từ trang /admin`;
    case "admin_close": return `Quản trị đóng máy ${entry.region} từ trang /admin`;
    case "key_created": return entry.floating
      ? `Tạo key ${entry.key} — máy bất kỳ ×${entry.slots ?? 1}`
      : `Tạo key ${entry.key} — máy ${(entry.regions ?? []).join(", ")}`;
    case "key_revoked": return `Thu hồi key ${entry.key}`;
    case "key_deleted": return `Xóa key ${entry.key}`;
    case "key_extended": return `Gia hạn key ${entry.key} đến ${fmtTime(entry.expiresAt)}`;
    default: return entry.event;
  }
}

// The usage journal lives in its own tab: the management tab no
// longer grows into an endless scroll, and the journal is only
// fetched (and rebuilt) while its tab is open.
let activeTab = "manage";
let usageLimit = 100;

async function refreshUsage() {
  const usage = await api(`/api/admin/usage?limit=${usageLimit}`)
    .catch(() => ({ entries: [] }));
  const entries = usage.entries ?? [];
  const scrollTop = usageList.scrollTop;
  usageList.replaceChildren();
  usageEmpty.hidden = entries.length > 0;
  for (const entry of entries) {
    const item = document.createElement("li");
    item.textContent = `${fmtTime(entry.at)} — ${describeUsage(entry)}`;
    usageList.append(item);
  }
  usageList.scrollTop = scrollTop;
  usageCount.textContent = entries.length ? `Đang hiện ${entries.length} dòng gần nhất` : "";
  usageMore.hidden = entries.length < usageLimit || usageLimit >= 500;
}

usageMore.addEventListener("click", () => {
  usageLimit = Math.min(500, usageLimit + 100);
  refreshUsage().catch(() => {});
});

for (const button of tabButtons) {
  button.addEventListener("click", () => {
    activeTab = button.dataset.tab;
    for (const other of tabButtons) {
      other.classList.toggle("active", other === button);
    }
    tabManage.hidden = activeTab !== "manage";
    tabRegions.hidden = activeTab !== "regions";
    tabUsage.hidden = activeTab !== "usage";
    if (activeTab === "regions") refreshRegions().catch(() => {});
    if (activeTab === "usage") refreshUsage().catch(() => {});
  });
}

// The region board lives in its own tab (like the usage journal):
// it is only fetched and rebuilt while that tab is open, so the
// management tab stays short.
async function refreshRegions() {
  const regionsData = await api("/api/admin/regions")
    .catch(() => ({ hostOnline: false, regions: [] }));
  regionsList.replaceChildren();
  document.getElementById("regions-host").textContent = regionsData.hostOnline
    ? "Điện thoại đang kết nối — mở/đóng máy ngay trên trang này."
    : "Điện thoại đang mất kết nối — không gửi được lệnh mở/đóng.";
  for (const region of regionsData.regions ?? []) {
    const item = document.createElement("div");
    item.className = "region-tile";
    item.dataset.state = region.state;
    const label = document.createElement("span");
    label.className = "region-tile-name";
    label.textContent = `Máy ${region.region}${region.name ? ` — ${region.name}` : ""}`;
    const state = document.createElement("span");
    state.className = "region-tile-state";
    state.textContent = region.state === "live" ? "ĐANG TRỰC TUYẾN"
      : region.state === "open" ? "ĐANG MỞ" : "ĐANG TẮT";
    const button = document.createElement("button");
    button.type = "button";
    button.className = "secondary";
    button.disabled = !regionsData.hostOnline;
    if (region.state === "off") {
      button.textContent = "Mở máy";
      button.addEventListener("click", () => regionCommand(region.region, "open"));
    } else {
      button.textContent = "Đóng máy";
      button.addEventListener("click", () => regionCommand(region.region, "close"));
    }
    const play = document.createElement("button");
    play.type = "button";
    play.textContent = "▶ Xem";
    play.disabled = !region.code;
    play.addEventListener("click", () => openRegionViewer(region, regionsData.hostOnline));
    const actions = document.createElement("div");
    actions.className = "region-tile-actions";
    actions.append(button, play);
    item.append(label, state, actions);
    regionsList.append(item);
  }
  if (!regionsList.children.length) {
    const item = document.createElement("p");
    item.className = "muted";
    item.textContent = "Chưa có máy nào — app chưa báo cáo, hoặc chưa máy nào được mở.";
    regionsList.append(item);
  }
}

async function refresh() {
  const [{ keys }, overview] = await Promise.all([
    api("/api/admin/keys"),
    api("/api/admin/overview").catch(() => null),
  ]);
  if (activeTab === "regions") refreshRegions().catch(() => {});
  if (activeTab === "usage") refreshUsage().catch(() => {});
  if (overview) {
    overviewEl.textContent =
      `Key đang hiệu lực: ${overview.keysActive ?? 0} · Hết hạn: ${overview.keysExpired ?? 0} · Đã thu hồi: ${overview.keysRevoked ?? 0}` +
      ` — Máy đang mở: ${overview.regionsLive ?? 0} · Đang có khách chơi: ${overview.regionsBusy ?? 0}` +
      ` — Điện thoại: ${overview.hostOnline ? "đang liên lạc với máy chủ" : "MẤT LIÊN LẠC với máy chủ"}`;
  }
  // The 10 s auto-refresh rebuilds this table; without this, a
  // half-typed extend value (and the focus) is wiped back to the
  // 30-day default, and clicking Gia hạn on the rebuilt row would
  // extend by the wrong amount.
  const extendDrafts = new Map();
  let extendFocusId = null;
  for (const tr of keysBody.querySelectorAll("tr")) {
    const id = tr.dataset.keyId;
    if (!id) continue;
    const input = tr.querySelector("input[type=number]");
    const unit = tr.querySelector("select");
    if (input) {
      extendDrafts.set(id, { value: input.value, unit: unit ? unit.value : "days" });
      if (document.activeElement === input) extendFocusId = id;
    }
  }
  keysBody.replaceChildren();
  keysEmpty.hidden = keys.length > 0;
  for (const entry of keys) {
    const row = document.createElement("tr");
    row.dataset.keyId = entry.id;
    const extendDays = document.createElement("input");
    extendDays.type = "number";
    extendDays.min = "0.05";
    extendDays.step = "any";
    extendDays.value = "30";
    const extendUnit = document.createElement("select");
    for (const [value, label] of [["days", "ngày"], ["hours", "giờ"], ["minutes", "phút"]]) {
      extendUnit.append(Object.assign(document.createElement("option"), { value, textContent: label }));
    }
    const draft = extendDrafts.get(entry.id);
    if (draft) {
      extendDays.value = draft.value;
      extendUnit.value = draft.unit;
    }
    const extendButton = document.createElement("button");
    extendButton.type = "button";
    extendButton.className = "secondary";
    extendButton.textContent = "Gia hạn";
    extendButton.addEventListener("click", async () => {
      extendButton.disabled = true;
      try {
        const amount = Number(extendDays.value) || 30;
        await api(`/api/admin/keys/${encodeURIComponent(entry.id)}/extend`, {
          method: "POST", body: JSON.stringify(durationPayload(extendUnit.value, amount)),
        });
        await refresh();
      } catch { extendButton.disabled = false; }
    });
    const revokeButton = document.createElement("button");
    revokeButton.type = "button";
    revokeButton.className = "danger";
    revokeButton.textContent = "Thu hồi";
    revokeButton.disabled = entry.status === "revoked";
    const entryRegions = entry.regions ?? [entry.region];
    revokeButton.addEventListener("click", async () => {
      if (!confirm(`Thu hồi key ${entry.key} (${machinesText(entry)})? Khách sẽ bị ngắt và không vào lại được.`)) return;
      revokeButton.disabled = true;
      try {
        await api(`/api/admin/keys/${encodeURIComponent(entry.id)}/revoke`, { method: "POST", body: "{}" });
        await refresh();
      } catch { revokeButton.disabled = false; }
    });
    const deleteButton = document.createElement("button");
    deleteButton.type = "button";
    deleteButton.className = "danger";
    deleteButton.textContent = "Xóa";
    deleteButton.addEventListener("click", async () => {
      if (!confirm(`Xóa hẳn key ${entry.key} (${machinesText(entry)})? Key biến mất khỏi danh sách, không khôi phục được. Khách đang chơi sẽ bị ngắt, máy của key này được thả ra ngay.`)) return;
      deleteButton.disabled = true;
      try {
        await api(`/api/admin/keys/${encodeURIComponent(entry.id)}/delete`, { method: "POST", body: "{}" });
        await refresh();
      } catch { deleteButton.disabled = false; }
    });
    const actions = document.createElement("td");
    actions.className = "actions";
    actions.append(extendDays, extendUnit, extendButton, revokeButton, deleteButton);
    const status = document.createElement("span");
    status.className = `status-${entry.status}`;
    status.textContent = STATUS_LABEL[entry.status] ?? entry.status;
    const keyCell = document.createElement("td");
    const code = document.createElement("code");
    code.textContent = entry.key;
    keyCell.append(code);
    const cells = [keyCell,
      Object.assign(document.createElement("td"), { textContent: machinesText(entry) }),
      Object.assign(document.createElement("td"), { textContent: entry.note || "—" }),
      Object.assign(document.createElement("td"), { textContent: (entry.metered
        ? `Giờ chơi: còn ${fmtDuration((entry.budgetMs ?? 0) - (entry.usedMs ?? 0))} / ${fmtDuration(entry.budgetMs)}`
        : fmtTime(entry.expiresAt)) + (entry.windowStartMin != null
          ? ` · Khung giờ ${fmtClock(entry.windowStartMin)}–${fmtClock(entry.windowEndMin)}` : "") }),
      (() => { const td = document.createElement("td"); td.append(status); return td; })(),
      Object.assign(document.createElement("td"), { textContent: fmtTime(entry.lastUsedAt) }),
      actions];
    row.append(...cells);
    keysBody.append(row);
  }
  if (extendFocusId) {
    const focusedRow = keysBody.querySelector(`tr[data-key-id="${extendFocusId}"]`);
    const focusedInput = focusedRow ? focusedRow.querySelector("input[type=number]") : null;
    if (focusedInput) focusedInput.focus();
  }
}

// regionCommand queues a remote open/close on the phone; the board
// re-renders from the next refresh, with one early refresh to catch the
// region coming up or going down.
async function regionCommand(region, action) {
  try {
    await api(`/api/admin/regions/${region}/${action}`, { method: "POST" });
  } catch { /* the next refresh shows the real state */ }
  setTimeout(() => refreshRegions().catch(() => {}), 2000);
}

loginForm.addEventListener("submit", async event => {
  event.preventDefault();
  publisherKey = loginKey.value.trim();
  if (!publisherKey) return;
  try {
    await api("/api/admin/keys");
    try { localStorage.setItem("ant-admin-key", publisherKey); } catch { /* storage unavailable */ }
    showApp();
    await refresh();
  } catch { /* api already showed the login error */ }
});

logoutButton.addEventListener("click", () => {
  publisherKey = "";
  try { localStorage.removeItem("ant-admin-key"); } catch { /* storage unavailable */ }
  showLogin();
});

createForm.addEventListener("submit", async event => {
  event.preventDefault();
  createError.textContent = "";
  const floating = createFloating.checked;
  const regions = floating ? [] : [...new Set(createRegions.value.split(/[,\s]+/).filter(Boolean).map(Number))];
  if (!floating && (!regions.length || regions.some(region => !Number.isInteger(region) || region < 1 || region > 64))) {
    createError.textContent = "Nhập các máy cách nhau dấu phẩy, mỗi máy từ 1 đến 64. Ví dụ: 20, 21, 22";
    return;
  }
  const slots = Number(createSlots.value);
  if (floating && (!Number.isInteger(slots) || slots < 1 || slots > 64)) {
    createError.textContent = "Số máy phải từ 1 đến 64.";
    return;
  }
  const windowStart = timeToMinutes(createWindowStart.value);
  const windowEnd = timeToMinutes(createWindowEnd.value);
  if ((windowStart === null) !== (windowEnd === null) || (windowStart !== null && windowStart === windowEnd)) {
    createError.textContent = "Khung giờ phải có cả giờ bắt đầu và giờ kết thúc, và hai giờ phải khác nhau (để trống cả hai = dùng cả ngày).";
    return;
  }
  const windowPayload = windowStart === null ? {} : { windowStart, windowEnd };
  try {
    const entry = await api("/api/admin/keys", {
      method: "POST",
      body: JSON.stringify({ regions, floating, slots: floating ? slots : 0,
        note: createNote.value.trim(), metered: createMetered.checked,
        ...windowPayload,
        ...durationPayload(createUnit.value, Number(createDays.value)) }),
    });
    createdKey.textContent = entry.key;
    createdInfo.textContent = (entry.metered
      ? `${machinesText(entry)} — ${fmtDuration(entry.budgetMs)} giờ chơi thực tế`
      : `${machinesText(entry)} — hết hạn ${fmtTime(entry.expiresAt)}`)
      + (entry.windowStartMin != null ? ` — chỉ dùng ${fmtClock(entry.windowStartMin)}–${fmtClock(entry.windowEndMin)} mỗi ngày` : "")
      + ` — Link vào thẳng: ${location.origin}/#k=${entry.key}`;
    createdBox.hidden = false;
    await refresh();
  } catch (error) {
    createError.textContent = error.message || "Không tạo được key.";
  }
});

copyKey.addEventListener("click", () => {
  navigator.clipboard?.writeText(createdKey.textContent).catch(() => {});
});

exportButton.addEventListener("click", async () => {
  exportButton.disabled = true;
  try {
    const response = await fetch("/api/admin/keys/export", {
      headers: { Authorization: `Bearer ${publisherKey}` },
    });
    if (!response.ok) throw new Error("export failed");
    const blob = await response.blob();
    const link = document.createElement("a");
    link.href = URL.createObjectURL(blob);
    link.download = "ant-keys.csv";
    link.click();
    setTimeout(() => URL.revokeObjectURL(link.href), 5_000);
  } catch { /* the button re-enables below */ } finally {
    exportButton.disabled = false;
  }
});

if (publisherKey) {
  api("/api/admin/keys").then(() => { showApp(); return refresh(); }).catch(() => {});
}
setInterval(() => { if (!appSection.hidden) refresh().catch(() => {}); }, 10_000);
document.addEventListener("visibilitychange", () => {
  if (!document.hidden && !appSection.hidden) refresh().catch(() => {});
});
