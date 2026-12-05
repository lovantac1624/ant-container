"use strict";

const loginSection = document.getElementById("login");
const appSection = document.getElementById("app");
const logoutButton = document.getElementById("logout");
const loginForm = document.getElementById("login-form");
const loginKey = document.getElementById("login-key");
const loginError = document.getElementById("login-error");
const createForm = document.getElementById("create-form");
const createRegions = document.getElementById("create-regions");

// machineLabel is how one machine reads in admin: its region number,
// plus the host device when it is not the default host — region
// numbers alone repeat across devices.
function machineLabel(machine) {
  return machine.host && machine.host !== "main"
    ? `${machine.region} (${machine.host})`
    : `${machine.region}`;
}

// machinesText is how a key's machines read everywhere in admin:
// the bound list, or the floating summary with its live holds.
function machinesText(entry) {
  if (entry.floating) {
    const heldMachines = entry.assignedMachines
      ?? (entry.assigned ?? []).map(region => ({ region }));
    const held = heldMachines.length ? ` · đang giữ máy ${heldMachines.map(machineLabel).join(", ")}` : "";
    return `Bất kỳ · tối đa ${entry.slots ?? 1} máy${held}`;
  }
  const machines = entry.machines ?? (entry.regions ?? [entry.region]).map(region => ({ region }));
  return machines.map(machineLabel).join(", ");
}
const createDays = document.getElementById("create-days");
const createUnit = document.getElementById("create-unit");
const createNote = document.getElementById("create-note");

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
  const hostSuffix = region.host && region.host !== "main" ? ` · máy chủ ${region.host}` : "";
  regionViewerTitle.textContent = `Máy ${region.region}${region.name ? ` — ${region.name}` : ""}${hostSuffix}`;
  regionViewer.hidden = false;
  // An off region gets the same remote-open command as Mở máy; the
  // embedded page waits for the region to come up on its own.
  if (region.state === "off" && hostOnline) regionCommand(region.region, "open", region.host);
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
const tabOrders = document.getElementById("tab-orders");
const tabUsage = document.getElementById("tab-usage");
const ordersBody = document.getElementById("orders-body");
const ordersEmpty = document.getElementById("orders-empty");
const ordersSummary = document.getElementById("orders-summary");
const unfulfilledList = document.getElementById("unfulfilled-list");
const unfulfilledEmpty = document.getElementById("unfulfilled-empty");
const exportButton = document.getElementById("export-keys");

const STATUS_LABEL = { active: "Đang hiệu lực", expired: "Hết hạn", revoked: "Đã thu hồi" };

let publisherKey = "";
// The admin key lives in sessionStorage, not localStorage: it is
// the shop's master key and should die with the tab. A key saved
// by an older version is migrated once and removed from
// localStorage.
try {
  publisherKey = sessionStorage.getItem("ant-admin-key") ?? "";
  if (!publisherKey) {
    publisherKey = localStorage.getItem("ant-admin-key") ?? "";
    if (publisherKey) {
      sessionStorage.setItem("ant-admin-key", publisherKey);
      localStorage.removeItem("ant-admin-key");
    }
  }
} catch { /* storage unavailable */ }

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
    case "order_created": return `Tạo đơn ${entry.order} (${entry.gateway ?? "payos"})`;
    case "order_paid": return `Đơn ${entry.order} đã trả — cấp key ${entry.key}`;
    case "order_paid_late": return `Đơn ${entry.orderId} trả trễ nhưng còn trong hạn ân — vẫn cấp key`;
    case "paid_unfulfilled": return `Đơn ${entry.orderId} có tiền vào nhưng KHÔNG cấp key (${entry.reason === "amount_mismatch" ? `sai số tiền: nhận ${entry.amount}, đúng ${entry.expected}` : "quá trễ"}) — cần hoàn tiền`;
    case "order_refund_marked": return `Đơn ${entry.orderId} ${entry.refunded ? "đã đánh dấu ĐÃ hoàn tiền" : "bỏ đánh dấu hoàn tiền"}`;
    case "trial_granted": return `Cấp key dùng thử ${entry.key}`; // historical entries only; the trial feature was removed 2026-12-02
    case "waitlist_joined": return `Khách đăng ký chờ máy: ${entry.contact}`;
    case "buyer_report": return `Khách báo lỗi${entry.key ? ` (key ${entry.key}` : ""}${entry.region ? `, máy ${entry.region}` : ""}${entry.key || entry.region ? ")" : ""}: ${entry.text}`;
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
    tabOrders.hidden = activeTab !== "orders";
    tabUsage.hidden = activeTab !== "usage";
    if (activeTab === "regions") refreshRegions().catch(() => {});
    if (activeTab === "orders") refreshOrders().catch(() => {});
    if (activeTab === "usage") refreshUsage().catch(() => {});
  });
}

// The orders tab: recent orders with a small revenue summary, and
// the paid-but-unfulfilled payments (wrong amount, or paid too
// late) that need a manual refund.
const ORDER_STATUS_LABEL = { pending: "Đang chờ trả", paid: "Đã trả", expired: "Hết hạn" };
async function refreshOrders() {
  const data = await api("/api/admin/orders").catch(() => ({ orders: [], unfulfilled: [] }));
  const orders = data.orders ?? [];
  ordersBody.replaceChildren();
  ordersEmpty.hidden = orders.length > 0;
  const dayAgo = Date.now() - 24 * 3600 * 1000;
  const weekAgo = Date.now() - 7 * 24 * 3600 * 1000;
  let dayVND = 0, weekVND = 0, dayUSD = 0, weekUSD = 0;
  for (const order of orders) {
    if (order.status === "paid" && order.paidAt) {
      const usd = order.gateway === "paypal";
      if (order.paidAt >= weekAgo) { if (usd) weekUSD += order.amount; else weekVND += order.amount; }
      if (order.paidAt >= dayAgo) { if (usd) dayUSD += order.amount; else dayVND += order.amount; }
    }
    const row = document.createElement("tr");
    const cells = [
      order.id,
      order.packageLabel + (order.renewal ? " (gia hạn)" : ""),
      order.amountText,
      String(order.machines),
      ORDER_STATUS_LABEL[order.status] ?? order.status,
      order.key ?? "—",
      fmtTime(order.createdAt),
    ];
    for (const text of cells) {
      const td = document.createElement("td");
      td.textContent = text;
      row.append(td);
    }
    const refundCell = document.createElement("td");
    if (order.refunded) {
      refundCell.textContent = "Đã hoàn";
    } else if (order.status !== "paid") {
      const button = document.createElement("button");
      button.type = "button";
      button.className = "secondary";
      button.textContent = "Đánh dấu đã hoàn tiền";
      button.addEventListener("click", async () => {
        button.disabled = true;
        try {
          await api(`/api/admin/orders/${encodeURIComponent(order.id)}/refund`, {
            method: "POST", body: JSON.stringify({ refunded: true }),
          });
          refreshOrders().catch(() => {});
        } catch { button.disabled = false; }
      });
      refundCell.append(button);
    }
    row.append(refundCell);
    ordersBody.append(row);
  }
  const money = (vnd, usd) => `${vnd.toLocaleString("vi-VN")}đ${usd ? ` + $${(usd / 100).toFixed(2)}` : ""}`;
  ordersSummary.textContent = `Doanh thu 24 giờ: ${money(dayVND, dayUSD)} · 7 ngày: ${money(weekVND, weekUSD)} (tính trên 100 đơn gần nhất)`;
  const unfulfilled = data.unfulfilled ?? [];
  unfulfilledList.replaceChildren();
  unfulfilledEmpty.hidden = unfulfilled.length > 0;
  for (const entry of unfulfilled) {
    const item = document.createElement("li");
    const reason = entry.reason === "amount_mismatch"
      ? `sai số tiền (nhận ${Number(entry.amount ?? 0).toLocaleString("vi-VN")}đ, đúng phải ${Number(entry.expected ?? 0).toLocaleString("vi-VN")}đ)`
      : "chuyển quá trễ so với hạn đơn";
    item.textContent = `${fmtTime(entry.at)} — đơn ${entry.orderId ?? "?"}: ${reason}`;
    unfulfilledList.append(item);
  }
  const waitlist = data.waitlist ?? [];
  const waitlistListEl = document.getElementById("waitlist-list");
  waitlistListEl.replaceChildren();
  document.getElementById("waitlist-empty").hidden = waitlist.length > 0;
  for (const entry of [...waitlist].reverse()) {
    const item = document.createElement("li");
    item.textContent = `${fmtTime(entry.at)} — ${entry.contact}`;
    waitlistListEl.append(item);
  }
}

// The region board lives in its own tab (like the usage journal):
// it is only fetched and rebuilt while that tab is open, so the
// management tab stays short.
async function refreshRegions() {
  const regionsData = await api("/api/admin/regions")
    .catch(() => ({ hostOnline: false, hosts: [], regions: [] }));
  regionsList.replaceChildren();
  // Per-host reachability: each device drives only its own machines.
  const hostOnline = new Map((regionsData.hosts ?? []).map(host => [host.id, host.online]));
  const hostSummary = (regionsData.hosts ?? [])
    .map(host => `${host.id === "main" ? "máy chính" : host.id}: ${host.online ? "đang kết nối" : "MẤT KẾT NỐI"}`)
    .join(" · ");
  document.getElementById("regions-host").textContent = regionsData.hostOnline
    ? `Đang kết nối (${hostSummary}) — mở/đóng máy ngay trên trang này.`
    : "Mọi điện thoại đang mất kết nối — không gửi được lệnh mở/đóng.";
  // Machines group under their host device, in board order.
  let currentHost = null;
  for (const region of regionsData.regions ?? []) {
    const host = region.host ?? "main";
    if (host !== currentHost) {
      currentHost = host;
      const header = document.createElement("div");
      header.className = "region-host-header";
      const headerLabel = document.createElement("span");
      headerLabel.textContent = host === "main"
        ? `Máy chủ chính ${hostOnline.get(host) ? "· đang kết nối" : "· mất kết nối"}`
        : `Máy chủ ${host} ${hostOnline.get(host) ? "· đang kết nối" : "· mất kết nối"}`;
      header.append(headerLabel);
      // A host that is not polling is a candidate for cleanup: it is
      // usually a renamed device's old identity. The server refuses
      // while anything of value still points at its machines, and
      // says why — that refusal is surfaced verbatim.
      if (!hostOnline.get(host)) {
        const deleteButton = document.createElement("button");
        deleteButton.type = "button";
        deleteButton.className = "danger";
        deleteButton.textContent = "Xóa máy chủ";
        deleteButton.addEventListener("click", () => deleteHost(host, deleteButton));
        header.append(deleteButton);
      }
      regionsList.append(header);
    }
    const online = hostOnline.get(host) ?? regionsData.hostOnline;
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
    button.disabled = !online;
    if (region.state === "off") {
      button.textContent = "Mở máy";
      button.addEventListener("click", () => regionCommand(region.region, "open", host));
    } else {
      button.textContent = "Đóng máy";
      button.addEventListener("click", () => regionCommand(region.region, "close", host));
    }
    const play = document.createElement("button");
    play.type = "button";
    play.textContent = "▶ Xem";
    play.disabled = !region.code;
    play.addEventListener("click", () => openRegionViewer(region, online));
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

function fmtVND(amount) {
  return `${Math.round(amount).toLocaleString("vi-VN")}đ`;
}

async function refresh() {
  const [{ keys }, overview, stats] = await Promise.all([
    api("/api/admin/keys"),
    api("/api/admin/overview").catch(() => null),
    api("/api/admin/stats").catch(() => null),
  ]);
  if (stats) {
    document.getElementById("admin-stats").hidden = false;
    document.getElementById("as-revenue-today").textContent = fmtVND(stats.revenueTodayVND ?? 0)
      + (stats.revenueTodayUSD ? ` + $${((stats.revenueTodayUSD ?? 0) / 100).toFixed(2)}` : "");
    document.getElementById("as-revenue-week").textContent = fmtVND(stats.revenueWeekVND ?? 0);
    document.getElementById("as-revenue-month").textContent = fmtVND(stats.revenueMonthVND ?? 0)
      + (stats.revenueMonthUSD ? ` + $${((stats.revenueMonthUSD ?? 0) / 100).toFixed(2)}` : "");
    document.getElementById("as-orders").textContent = `${stats.ordersPaidToday ?? 0} / ${stats.ordersPaidTotal ?? 0}`;
    document.getElementById("as-occupancy").textContent =
      `${stats.machinesRented ?? 0}/${stats.machinesTotal ?? 0} · ${stats.occupancyPct ?? 0}%`;
    document.getElementById("as-expiring").textContent = String(stats.keysExpiring24h ?? 0);
    document.getElementById("as-top").textContent = stats.topPackage
      ? `Gói bán chạy nhất: ${stats.topPackage} (${stats.topPackageSales ?? 0} đơn đã thanh toán)`
      : "";
  }
  if (activeTab === "regions") refreshRegions().catch(() => {});
  if (activeTab === "orders") refreshOrders().catch(() => {});
  if (activeTab === "usage") refreshUsage().catch(() => {});
  if (overview) {
    overviewEl.textContent =
      `Key đang hiệu lực: ${overview.keysActive ?? 0} · Hết hạn: ${overview.keysExpired ?? 0} · Đã thu hồi: ${overview.keysRevoked ?? 0}` +
      ` — Máy đang mở: ${overview.regionsLive ?? 0} · Đang có khách chơi: ${overview.regionsBusy ?? 0}` +
      ` — Điện thoại: ${overview.hostOnline ? "đang liên lạc với máy chủ" : "MẤT LIÊN LẠC với máy chủ"}`;
  }
  // Keys about to lapse are the cheapest customers to keep: list
  // them here so the owner can nudge them on Zalo before they go.
  const expiringEl = document.getElementById("expiring");
  const soon = keys.filter(entry => entry.status === "active"
    && entry.expiresAt > Date.now() && entry.expiresAt - Date.now() < 24 * 3600 * 1000);
  expiringEl.textContent = soon.length
    ? "Sắp hết hạn (<24h): " + soon.map(entry =>
      `${entry.key}${entry.note ? ` (${entry.note})` : ""} — ${fmtTime(entry.expiresAt)}`).join(" · ")
    : "";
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
      const amount = Number(extendDays.value);
      if (!(amount > 0)) {
        // An emptied field must not silently become 30 days.
        extendDays.focus();
        extendDays.style.borderColor = "#e05a5a";
        return;
      }
      extendDays.style.borderColor = "";
      extendButton.disabled = true;
      try {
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
    // One-tap renewal nudge: copies a ready-to-send Zalo message
    // with the buyer's own one-tap renewal link, so following up
    // an expiring key takes seconds instead of typing.
    const remindButton = document.createElement("button");
    remindButton.type = "button";
    remindButton.className = "secondary";
    remindButton.textContent = "Nhắc hạn";
    remindButton.hidden = entry.status !== "active";
    remindButton.addEventListener("click", async () => {
      const message = `Chào bạn, key ${entry.key} của bạn sẽ hết hạn lúc ${fmtTime(entry.expiresAt)}. `
        + `Gia hạn ngay tại ${location.origin}/status#renew=${entry.key} để giữ nguyên máy và dữ liệu game nhé!`;
      try {
        await navigator.clipboard.writeText(message);
        remindButton.textContent = "Đã chép ✓";
        setTimeout(() => { remindButton.textContent = "Nhắc hạn"; }, 2500);
      } catch {
        prompt("Chép tin nhắn này gửi cho khách:", message);
      }
    });
    const actions = document.createElement("td");
    actions.className = "actions";
    actions.append(extendDays, extendUnit, extendButton, remindButton, revokeButton, deleteButton);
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
      Object.assign(document.createElement("td"), { textContent: fmtTime(entry.expiresAt) }),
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

// deleteHost removes one offline host device from the shop entirely
// (the cleanup for a renamed device's old identity). The server
// refuses while the host is online, a live key still holds its
// machines, a wipe is pending or a buyer session is live — and the
// refusal text is shown verbatim so the operator knows what to fix.
async function deleteHost(host, button) {
  const label = host === "main" ? "máy chủ chính" : `máy chủ ${host}`;
  if (!confirm(`Xóa hẳn ${label}? Mọi máy và mã phòng của thiết bị này biến mất khỏi shop, không khôi phục được. Chỉ xóa được khi thiết bị đang mất kết nối và không máy nào còn gắn key còn hiệu lực.`)) return;
  button.disabled = true;
  try {
    await api(`/api/admin/hosts/${encodeURIComponent(host)}/delete`, { method: "POST", body: "{}" });
    await refreshRegions();
  } catch (error) {
    alert(error.message || "Không xóa được máy chủ.");
    button.disabled = false;
    refreshRegions().catch(() => {});
  }
}

// regionCommand queues a remote open/close on the machine's own host
// phone; the board re-renders from the next refresh, with one early
// refresh to catch the region coming up or going down.
async function regionCommand(region, action, host) {
  try {
    const query = host && host !== "main" ? `?host=${encodeURIComponent(host)}` : "";
    await api(`/api/admin/regions/${region}/${action}${query}`, { method: "POST" });
  } catch { /* the next refresh shows the real state */ }
  setTimeout(() => refreshRegions().catch(() => {}), 2000);
}

loginForm.addEventListener("submit", async event => {
  event.preventDefault();
  publisherKey = loginKey.value.trim();
  if (!publisherKey) return;
  try {
    await api("/api/admin/keys");
    try { sessionStorage.setItem("ant-admin-key", publisherKey); } catch { /* storage unavailable */ }
    showApp();
    await refresh();
  } catch { /* api already showed the login error */ }
});

logoutButton.addEventListener("click", () => {
  publisherKey = "";
  try {
    sessionStorage.removeItem("ant-admin-key");
    localStorage.removeItem("ant-admin-key");
  } catch { /* storage unavailable */ }
  showLogin();
});

createForm.addEventListener("submit", async event => {
  event.preventDefault();
  createError.textContent = "";
  // Each token is a machine: "20" on the main device, or "pad2:20" on
  // the host device whose Mã máy chủ is pad2.
  const tokens = createRegions.value.split(/[,\s]+/).filter(Boolean);
  const machines = [];
  const seenMachines = new Set();
  for (const token of tokens) {
    const match = /^(?:([A-Za-z0-9_-]{1,32}):)?(\d{1,2})$/.exec(token);
    if (!match) {
      createError.textContent = "Nhập các máy cách nhau dấu phẩy, mỗi máy từ 1 đến 64; máy ở thiết bị phụ viết dạng mã-máy-chủ:máy. Ví dụ: 20, 21, pad2:3";
      return;
    }
    const machine = { region: Number(match[2]) };
    if (match[1]) machine.host = match[1].toLowerCase();
    if (machine.region < 1 || machine.region > 64) {
      createError.textContent = "Nhập các máy cách nhau dấu phẩy, mỗi máy từ 1 đến 64; máy ở thiết bị phụ viết dạng mã-máy-chủ:máy. Ví dụ: 20, 21, pad2:3";
      return;
    }
    const dedupe = `${machine.host ?? "main"}:${machine.region}`;
    if (!seenMachines.has(dedupe)) {
      seenMachines.add(dedupe);
      machines.push(machine);
    }
  }
  if (!machines.length) {
    createError.textContent = "Nhập các máy cách nhau dấu phẩy, mỗi máy từ 1 đến 64. Ví dụ: 20, 21, 22";
    return;
  }
  try {
    const entry = await api("/api/admin/keys", {
      method: "POST",
      body: JSON.stringify({ machines,
        note: createNote.value.trim(),
        ...durationPayload(createUnit.value, Number(createDays.value)) }),
    });
    createdKey.textContent = entry.key;
    createdInfo.textContent = `${machinesText(entry)} — hết hạn ${fmtTime(entry.expiresAt)}`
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
