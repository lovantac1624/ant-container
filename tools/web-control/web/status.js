"use strict";

const machinesList = document.getElementById("machines");
const machinesEmpty = document.getElementById("machines-empty");
const hostNote = document.getElementById("host-note");
const shopTitle = document.getElementById("shop-title");
const shopPackages = document.getElementById("shop-packages");
const shopPackagesLabel = document.getElementById("shop-packages-label");
const shopMessage = document.getElementById("shop-message");
const shopCopy = document.getElementById("shop-copy");
const shopContact = document.getElementById("shop-contact");
const shopPay = document.getElementById("shop-pay");
const shopPayButton = document.getElementById("shop-pay-button");
const shopPaypalButton = document.getElementById("shop-paypal-button");
const shopPayHint = document.getElementById("shop-pay-hint");
const shopOrder = document.getElementById("shop-order");
const shopOrderStatus = document.getElementById("shop-order-status");
const shopOrderLink = document.getElementById("shop-order-link");
const shopOrderLinkRow = document.getElementById("shop-order-link-row");
const shopKey = document.getElementById("shop-key");
const shopKeyCode = document.getElementById("shop-key-code");
const shopKeyCopy = document.getElementById("shop-key-copy");
const shopKeyPlay = document.getElementById("shop-key-play");
const shopEmpty = document.getElementById("shop-empty");
const buyModal = document.getElementById("buy-modal");
document.getElementById("buy-open").addEventListener("click", () => { buyModal.hidden = false; });
document.getElementById("buy-close").addEventListener("click", () => { buyModal.hidden = true; });
buyModal.addEventListener("click", (event) => { if (event.target === buyModal) buyModal.hidden = true; });
document.addEventListener("keydown", (event) => { if (event.key === "Escape") buyModal.hidden = true; });

const STATE_LABEL = { free: "Đang trống — thuê là chơi ngay", busy: "Đang có người chơi", rented: "Đã có người thuê", off: "Đang tắt — mua key vẫn mở từ xa được" };

// Buy-modal choices: with online payment configured, the packages
// are the tappable chips; otherwise each free-text price line is.
// Keys are not bound to a machine — the chosen package composes
// the message the buyer copies into the shop chat, and at play
// time the key is assigned whichever machine is free. Selections
// survive refreshes.
let buyPackage = "";
let buyPkg = null;

function updateBuyMessage() {
  let message = "Tôi muốn mua key";
  if (buyPkg) message += ` gói "${buyPkg.label} — ${buyPkg.amountText}"`;
  else if (buyPackage) message += ` gói "${buyPackage}"`;
  shopMessage.value = message + ".";
}

function renderBuyChoices(shop) {
  shopPackages.replaceChildren();
  if (shop.packages?.length) {
    for (const pkg of shop.packages) {
      const chip = document.createElement("button");
      chip.type = "button";
      chip.className = "chip";
      chip.textContent = `${pkg.label} — ${pkg.amountText}`;
      chip.dataset.active = buyPkg?.id === pkg.id ? "true" : "false";
      chip.addEventListener("click", () => {
        buyPkg = buyPkg?.id === pkg.id ? null : pkg;
        renderBuyChoices(shop);
      });
      shopPackages.append(chip);
    }
  } else {
    for (const line of (shop.prices ?? "").split("\n").map((s) => s.trim()).filter(Boolean)) {
      const chip = document.createElement("button");
      chip.type = "button";
      chip.className = "chip";
      chip.textContent = line;
      chip.dataset.active = line === buyPackage ? "true" : "false";
      chip.addEventListener("click", () => {
        buyPackage = buyPackage === line ? "" : line;
        renderBuyChoices(shop);
      });
      shopPackages.append(chip);
    }
  }
  shopPackagesLabel.hidden = !shopPackages.children.length;
  shopPay.hidden = !(shop.online || shop.paypalOnline);
  shopPayButton.hidden = !shop.online;
  shopPaypalButton.hidden = !shop.paypalOnline || !buyPkg || !buyPkg.usdText;
  if (buyPkg?.usdText) shopPaypalButton.textContent = `Pay with PayPal — ${buyPkg.usdText}`;
  updateBuyMessage();
}

shopCopy.addEventListener("click", async () => {
  try {
    await navigator.clipboard.writeText(shopMessage.value);
  } catch {
    shopMessage.select();
    document.execCommand("copy");
  }
  shopCopy.textContent = "Đã chép ✓";
  setTimeout(() => { shopCopy.textContent = "Chép tin nhắn"; }, 2000);
});

// Online payment: creating an order returns the PayOS checkout
// page; the page then polls the order until the webhook lands and
// the server issues the key, which is shown right here.
let currentOrder = null;
let orderTimer = null;

function showOrder(id, checkoutUrl) {
  currentOrder = id;
  shopOrder.hidden = false;
  shopKey.hidden = true;
  shopOrderLinkRow.hidden = false;
  if (checkoutUrl) shopOrderLink.href = checkoutUrl;
  shopOrderStatus.textContent = "Đang chờ thanh toán…";
  clearInterval(orderTimer);
  orderTimer = setInterval(pollOrder, 3000);
  pollOrder();
}

async function pollOrder() {
  if (!currentOrder) return;
  try {
    const response = await fetch(`/api/shop/order/${currentOrder}`);
    if (!response.ok) return;
    const data = await response.json();
    if (data.status === "paid") {
      clearInterval(orderTimer);
      localStorage.removeItem("ant-order");
      shopOrderStatus.textContent = "";
      shopOrderLinkRow.hidden = true;
      shopKey.hidden = false;
      shopKeyCode.textContent = data.key;
      shopKeyPlay.href = `/#k=${encodeURIComponent(data.key)}`;
    } else if (data.status === "expired") {
      clearInterval(orderTimer);
      localStorage.removeItem("ant-order");
      shopOrderStatus.textContent = "Đơn đã hết hạn — chọn gói rồi bấm nút thanh toán để tạo đơn mới.";
    } else if (data.checkoutUrl) {
      shopOrderLink.href = data.checkoutUrl;
    }
  } catch { /* keep polling */ }
}

async function payWith(gateway) {
  if (!buyPkg) {
    shopPayHint.textContent = "Chọn gói trước đã.";
    return;
  }
  shopPayHint.textContent = "";
  shopPayButton.disabled = true;
  shopPaypalButton.disabled = true;
  try {
    const response = await fetch("/api/shop/order", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ packageId: buyPkg.id, gateway }),
    });
    const data = await response.json();
    if (!response.ok) throw new Error(data.error ?? "order failed");
    localStorage.setItem("ant-order", data.id);
    showOrder(data.id, data.checkoutUrl);
    window.open(data.checkoutUrl, "_blank");
  } catch {
    shopPayHint.textContent = "Không tạo được đơn, thử lại sau.";
  }
  shopPayButton.disabled = false;
  shopPaypalButton.disabled = false;
}

shopPayButton.addEventListener("click", () => payWith("payos"));
shopPaypalButton.addEventListener("click", () => payWith("paypal"));

shopKeyCopy.addEventListener("click", async () => {
  try { await navigator.clipboard.writeText(shopKeyCode.textContent); } catch { /* the key stays visible to copy by hand */ }
  shopKeyCopy.textContent = "Đã chép ✓";
  setTimeout(() => { shopKeyCopy.textContent = "Sao chép key"; }, 2000);
});

// Coming back from the PayOS page (or reloading mid-payment)
// resumes watching the order.
const resumeOrder = new URLSearchParams(location.search).get("order") ?? localStorage.getItem("ant-order");
if (location.search) {
  // The return URL carries the order id plus the gateway's own
  // token/PayerID params. Once read, scrub them from the address
  // bar so a refresh starts clean instead of resurrecting the
  // finished order on every F5. A still-pending order keeps
  // resuming through localStorage until it is paid or expired.
  history.replaceState(null, "", location.pathname + location.hash);
}
if (resumeOrder) {
  buyModal.hidden = false;
  showOrder(resumeOrder);
}

async function refresh() {
  try {
    const response = await fetch("/api/status");
    if (!response.ok) return;
    const data = await response.json();
    const shop = data.shop ?? {};
    if (shop.title) shopTitle.textContent = shop.title;
    shopEmpty.hidden = Boolean(shop.prices || shop.contact);
    if (shop.contact) {
      shopContact.hidden = false;
      if (/^https?:\/\//.test(shop.contact)) {
        shopContact.href = shop.contact;
        shopContact.textContent = "Liên hệ mua key";
      } else {
        shopContact.removeAttribute("href");
        shopContact.textContent = `Liên hệ mua key: ${shop.contact}`;
      }
    } else {
      shopContact.hidden = true;
    }
    hostNote.textContent = data.hostOnline
      ? "Máy đang tắt vẫn mở từ xa được ngay sau khi bạn nhập key."
      : "";
    machinesList.replaceChildren();
    machinesEmpty.hidden = (data.regions ?? []).length > 0;
    for (const region of data.regions ?? []) {
      const item = document.createElement("li");
      const dot = document.createElement("span");
      dot.className = "dot";
      dot.dataset.state = region.state;
      const text = document.createElement("span");
      const name = document.createElement("span");
      name.className = "machine-name";
      name.textContent = `${region.name ? `${region.name} · ` : ""}Máy ${region.region}`;
      const state = document.createElement("span");
      state.className = "machine-state";
      state.textContent = STATE_LABEL[region.state] ?? region.state;
      text.append(name, state);
      item.append(dot, text);
      machinesList.append(item);
    }
    renderBuyChoices(shop);
  } catch { /* keep the last rendered state */ }
}

refresh();
setInterval(refresh, 15_000);

const keyForm = document.getElementById("key-check-form");
const keyInput = document.getElementById("key-check-input");
const keyResult = document.getElementById("key-check-result");

function formatDuration(ms) {
  if (!Number.isFinite(ms) || ms <= 0) return "0 phút";
  const totalMinutes = Math.floor(ms / 60_000);
  const days = Math.floor(totalMinutes / 1440);
  const hours = Math.floor((totalMinutes % 1440) / 60);
  const minutes = totalMinutes % 60;
  const parts = [];
  if (days > 0) parts.push(`${days} ngày`);
  if (hours > 0) parts.push(`${hours} giờ`);
  if (minutes > 0 || parts.length === 0) parts.push(`${minutes} phút`);
  return parts.join(" ");
}

function formatClockMinute(minuteOfDay) {
  const h = String(Math.floor(minuteOfDay / 60)).padStart(2, "0");
  const m = String(minuteOfDay % 60).padStart(2, "0");
  return `${h}:${m}`;
}

function keyErrorText(status, body) {
  if (status === 404) return "Không tìm thấy key này — kiểm tra lại các ký tự đã nhập.";
  if (status === 429) return "Thử sai quá nhiều lần — chờ ít phút rồi thử lại.";
  if (status === 403) {
    if (body.includes("revoked")) return "Key này đã bị thu hồi.";
    if (body.includes("out of play time")) return "Key này đã hết giờ chơi.";
    return "Key này đã hết hạn.";
  }
  return "Không kiểm tra được key lúc này — thử lại sau.";
}

let keyCheckSeq = 0;

keyForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  const seq = ++keyCheckSeq;
  const keyValue = keyInput.value.trim();
  keyResult.hidden = false;
  keyResult.replaceChildren();
  const note = document.createElement("p");
  note.className = "muted";
  note.textContent = "Đang kiểm tra…";
  keyResult.append(note);
  if (!keyValue) {
    note.textContent = "Hãy nhập key trước đã.";
    note.className = "error";
    return;
  }
  try {
    const response = await fetch(`/api/keys/${encodeURIComponent(keyValue)}/info`, { method: "POST" });
    if (seq !== keyCheckSeq) return; // A newer check superseded this one.
    if (!response.ok) {
      note.textContent = keyErrorText(response.status, await response.text());
      note.className = "error";
      return;
    }
    const data = await response.json();
    keyResult.replaceChildren();
    const summary = document.createElement("p");
    if (data.metered) {
      summary.textContent = `Giờ chơi còn lại: ${formatDuration(data.keyRemainingMs ?? 0)}`;
    } else {
      const remaining = (data.keyExpiresAt ?? 0) - Date.now();
      const until = new Date(data.keyExpiresAt ?? 0);
      summary.textContent = `Key còn hạn ${formatDuration(remaining)} (đến ${until.toLocaleString("vi-VN")})`;
    }
    keyResult.append(summary);
    if (data.window) {
      const windowLine = document.createElement("p");
      windowLine.className = "muted";
      windowLine.textContent = `Khung giờ chơi: ${formatClockMinute(data.window.startMin)}–${formatClockMinute(data.window.endMin)}`
        + (data.window.active ? " · đang trong khung giờ" : " · hiện ngoài khung giờ");
      keyResult.append(windowLine);
    }
    if (!data.hostOnline) {
      const offline = document.createElement("p");
      offline.className = "muted";
      offline.textContent = "Điện thoại cho thuê đang mất kết nối — các máy sẽ mở lại khi máy chủ kết nối trở lại.";
      keyResult.append(offline);
    }
    const list = document.createElement("ul");
    for (const region of data.regions ?? []) {
      const item = document.createElement("li");
      const dot = document.createElement("span");
      dot.className = "dot";
      dot.dataset.state = !region.live ? "off" : (region.busy ? "busy" : "free");
      const text = document.createElement("span");
      const name = document.createElement("span");
      name.className = "machine-name";
      name.textContent = `${region.name ? `${region.name} · ` : ""}Máy ${region.region}`;
      const state = document.createElement("span");
      state.className = "machine-state";
      state.textContent = !region.live
        ? (data.hostOnline ? "Đang tắt — mở từ xa được khi vào chơi" : "Đang tắt")
        : (region.busy ? "Đang có người chơi" : "Đang trống — vào chơi ngay");
      text.append(name, state);
      item.append(dot, text);
      list.append(item);
    }
    keyResult.append(list);
    const play = document.createElement("p");
    const playLink = document.createElement("a");
    playLink.href = `/#k=${encodeURIComponent(keyValue)}`;
    playLink.textContent = "Vào chơi với key này";
    play.append(playLink);
    keyResult.append(play);
  } catch {
    if (seq !== keyCheckSeq) return;
    note.textContent = "Không kiểm tra được key lúc này — thử lại sau.";
    note.className = "error";
    if (!keyResult.contains(note)) keyResult.append(note);
  }
});
