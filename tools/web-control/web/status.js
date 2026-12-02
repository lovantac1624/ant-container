"use strict";

const machinesList = document.getElementById("machines");
const machinesEmpty = document.getElementById("machines-empty");
const hostNote = document.getElementById("host-note");
const shopTitle = document.getElementById("shop-title");
const shopPackages = document.getElementById("shop-packages");
const shopPackagesLabel = document.getElementById("shop-packages-label");
const shopMachinesWrap = document.getElementById("shop-machines-wrap");
const shopMachines = document.getElementById("shop-machines");
const shopMachinesLeft = document.getElementById("shop-machines-left");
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
const buyTitle = document.getElementById("buy-title");
const shopRenewWrap = document.getElementById("shop-renew-wrap");
const shopRenewKey = document.getElementById("shop-renew-key");
const shopRenewCheck = document.getElementById("shop-renew-check");
const shopRenewInfo = document.getElementById("shop-renew-info");
const shopKeyTitle = document.getElementById("shop-key-title");
document.getElementById("buy-open").addEventListener("click", () => openBuy());
document.getElementById("renew-open").addEventListener("click", () => openRenew());
document.getElementById("buy-close").addEventListener("click", () => { buyModal.hidden = true; });
buyModal.addEventListener("click", (event) => { if (event.target === buyModal) buyModal.hidden = true; });
document.addEventListener("keydown", (event) => { if (event.key === "Escape") buyModal.hidden = true; });

const STATE_LABEL = { free: "Đang trống — thuê là chơi ngay", busy: "Đang có người chơi", rented: "Đã có người thuê", off: "Đang tắt — mua key vẫn mở từ xa được" };

// Buy-modal choices: with online payment configured, the packages
// are the tappable chips; otherwise each free-text price line is.
// The buyer also picks a machine count — the price scales from the
// package's per-machine price and the issued key carries that many
// machines.
let buyPackage = "";
let buyPkg = null;
let buyMachines = 1;

// Renewal mode: the same modal extends an existing key instead of
// selling a new one. The key's own machine count prices the order
// (renewMachines, from the renew-info check); fulfillment adds the
// package duration onto that very key, so the buyer keeps their
// machines and game data.
let renewMode = false;
let renewKeyValue = "";
let renewMachines = 0;

function openBuy() {
  renewMode = false;
  renewKeyValue = "";
  renewMachines = 0;
  buyTitle.textContent = "Mua key";
  shopRenewWrap.hidden = true;
  buyModal.hidden = false;
  refresh();
}

function openRenew(prefill = "") {
  renewMode = true;
  renewKeyValue = "";
  renewMachines = 0;
  buyTitle.textContent = "Gia hạn key";
  shopRenewWrap.hidden = false;
  shopRenewKey.value = prefill;
  shopRenewInfo.textContent = "";
  buyModal.hidden = false;
  refresh();
  if (prefill) checkRenewKey();
}

async function checkRenewKey() {
  const keyValue = shopRenewKey.value.replace(/\s+/g, "").toUpperCase();
  renewKeyValue = "";
  renewMachines = 0;
  if (!keyValue) {
    shopRenewInfo.textContent = "Nhập key trước đã.";
    refresh();
    return;
  }
  shopRenewInfo.textContent = "Đang kiểm tra…";
  try {
    const response = await fetch("/api/shop/renew-info", {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ key: keyValue }),
    });
    const data = await response.json();
    if (!response.ok) {
      shopRenewInfo.textContent = response.status === 403
        ? "Key đã bị thu hồi — không gia hạn được. Liên hệ shop để được hỗ trợ."
        : response.status === 429
          ? "Thử sai quá nhiều lần — chờ ít phút rồi thử lại."
          : "Không tìm thấy key này — kiểm tra lại các ký tự đã nhập.";
      refresh();
      return;
    }
    renewKeyValue = keyValue;
    renewMachines = data.machines ?? 1;
    shopRenewInfo.textContent = data.status === "active"
      ? `Key có ${renewMachines} máy · còn hạn đến ${new Date(data.expiresAt).toLocaleString("vi-VN")}. Chọn gói để cộng thêm hạn — máy và dữ liệu game giữ nguyên.`
      : `Key có ${renewMachines} máy · đã hết hạn. Chọn gói để gia hạn — máy và dữ liệu game giữ nguyên.`;
  } catch {
    shopRenewInfo.textContent = "Không kiểm tra được key lúc này — thử lại sau.";
  }
  refresh();
}

shopRenewCheck.addEventListener("click", checkRenewKey);

function fmtVND(amount) {
  return String(Math.trunc(amount)).replace(/\B(?=(\d{3})+(?!\d))/g, ".") + "đ";
}

function fmtUSD(cents) {
  return `$${Math.floor(cents / 100)}.${String(cents % 100).padStart(2, "0")}`;
}

// priceMachines is the count the price scales by: the picker's
// count for a new key, the key's own count for a renewal.
function priceMachines() {
  return renewMode ? renewMachines : buyMachines;
}

function scaledVND(pkg) {
  return Math.floor(pkg.amount * priceMachines() / (pkg.machines || 1));
}

function scaledUSD(pkg) {
  return Math.floor((pkg.usdCents || 0) * priceMachines() / (pkg.machines || 1));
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
  // Machine-count chips exist only for real packages (an order is
  // what carries the count; free-text price lines cannot). The
  // count is capped at the machines still unrented — the shop never
  // sells a machine another live key already holds.
  const machinesLeft = shop.machinesLeft ?? null;
  shopMachines.replaceChildren();
  if (shop.packages?.length) {
    const cap = machinesLeft == null ? 5 : Math.min(5, machinesLeft);
    if (buyMachines > cap && cap > 0) buyMachines = cap;
    for (let count = 1; count <= cap; count++) {
      const chip = document.createElement("button");
      chip.type = "button";
      chip.className = "chip";
      chip.textContent = `${count} máy`;
      chip.dataset.active = buyMachines === count ? "true" : "false";
      chip.addEventListener("click", () => {
        buyMachines = count;
        renderBuyChoices(shop);
      });
      shopMachines.append(chip);
    }
  }
  shopMachinesWrap.hidden = renewMode || (!shopMachines.children.length && machinesLeft !== 0);
  shopMachinesLeft.textContent = machinesLeft == null ? ""
    : machinesLeft > 0
      ? `Còn ${machinesLeft} máy chưa có người thuê`
      : "Đã hết máy chưa có người thuê — quay lại sau hoặc liên hệ shop nhé.";
  document.getElementById("shop-waitlist").hidden = renewMode || machinesLeft !== 0;
  shopPackagesLabel.hidden = !shopPackages.children.length;
  shopPay.hidden = !(shop.online || shop.paypalOnline);
  // Sold out of unrented machines: payment stays visible (the
  // section explains why) but cannot start a checkout. A renewal
  // instead waits for a checked key — it needs no free machine.
  const payBlocked = renewMode ? !renewMachines : machinesLeft === 0;
  shopPayButton.disabled = payBlocked;
  shopPaypalButton.disabled = payBlocked;
  shopPayButton.hidden = !shop.online;
  shopPayButton.textContent = buyPkg
    ? `Thanh toán VietQR — ${fmtVND(scaledVND(buyPkg))}`
    : "Thanh toán VietQR";
  // PayPal shows from the start, like VietQR; it hides only when
  // the picked package has no USD price.
  shopPaypalButton.hidden = !shop.paypalOnline || (buyPkg && !buyPkg.usdText);
  shopPaypalButton.textContent = buyPkg?.usdText
    ? `Pay with PayPal — ${fmtUSD(scaledUSD(buyPkg))}`
    : "Pay with PayPal";
}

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
      shopKeyTitle.textContent = data.renewal ? "Gia hạn thành công!" : "Thanh toán thành công!";
      shopOrderStatus.textContent = data.renewal && data.keyExpiresAt
        ? `Hạn mới của key đến ${new Date(data.keyExpiresAt).toLocaleString("vi-VN")}`
        : "";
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
  if (renewMode && !renewKeyValue) {
    shopPayHint.textContent = "Nhập key rồi bấm Kiểm tra trước đã.";
    return;
  }
  shopPayHint.textContent = "";
  shopPayButton.disabled = true;
  shopPaypalButton.disabled = true;
  // Open the payment tab NOW, inside the click gesture: opening it
  // after the order fetch returns is treated as a popup and blocked
  // on mobile browsers. It is navigated once the checkout URL
  // exists and closed again if the order fails.
  const payTab = window.open("", "_blank");
  try {
    const response = await fetch("/api/shop/order", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(renewMode
        ? { packageId: buyPkg.id, gateway, renewKey: renewKeyValue }
        : { packageId: buyPkg.id, gateway, machines: buyMachines }),
    });
    const data = await response.json();
    if (!response.ok) {
      payTab?.close();
      // The capacity refusal carries how many machines remain:
      // explain it in the buyer's words and refresh the picker.
      if (data.machinesLeft != null) {
        shopPayHint.textContent = data.machinesLeft > 0
          ? `Chỉ còn ${data.machinesLeft} máy chưa có người thuê — giảm số máy rồi thử lại.`
          : "Đã hết máy chưa có người thuê — quay lại sau hoặc liên hệ shop nhé.";
        refresh();
      } else {
        shopPayHint.textContent = "Không tạo được đơn, thử lại sau.";
      }
      shopPayButton.disabled = false;
      shopPaypalButton.disabled = false;
      return;
    }
    localStorage.setItem("ant-order", data.id);
    showOrder(data.id, data.checkoutUrl);
    if (payTab) payTab.location = data.checkoutUrl;
  } catch {
    payTab?.close();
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

function keyErrorText(status, body) {
  if (status === 404) return "Không tìm thấy key này — kiểm tra lại các ký tự đã nhập.";
  if (status === 429) return "Thử sai quá nhiều lần — chờ ít phút rồi thử lại.";
  if (status === 403) {
    if (body.includes("revoked")) return "Key này đã bị thu hồi.";
    return "Key này đã hết hạn.";
  }
  return "Không kiểm tra được key lúc này — thử lại sau.";
}

// renewShortcut is the "renew this key" link offered wherever a
// key has just been identified: it opens the buy modal in renewal
// mode with the key filled in and checked.
function renewShortcut(keyValue) {
  const button = document.createElement("button");
  button.type = "button";
  button.className = "chip";
  button.textContent = "Gia hạn key này";
  button.addEventListener("click", () => openRenew(keyValue.toUpperCase().replace(/-/g, "")));
  return button;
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
      const bodyText = await response.text();
      note.textContent = keyErrorText(response.status, bodyText);
      note.className = "error";
      // An expired key is exactly what renewal is for.
      if (response.status === 403 && !bodyText.includes("revoked")) {
        keyResult.append(renewShortcut(keyValue));
      }
      return;
    }
    const data = await response.json();
    keyResult.replaceChildren();
    const summary = document.createElement("p");
    const remaining = (data.keyExpiresAt ?? 0) - Date.now();
    const until = new Date(data.keyExpiresAt ?? 0);
    summary.textContent = `Key còn hạn ${formatDuration(remaining)} (đến ${until.toLocaleString("vi-VN")})`;
    keyResult.append(summary);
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
    play.append(playLink, " · ", renewShortcut(keyValue));
    keyResult.append(play);
  } catch {
    if (seq !== keyCheckSeq) return;
    note.textContent = "Không kiểm tra được key lúc này — thử lại sau.";
    note.className = "error";
    if (!keyResult.contains(note)) keyResult.append(note);
  }
});

// --- Free trial: one 30-minute key per visitor per day while a
// spare machine exists. The server enforces every limit; this
// only renders the outcome.
const trialButton = document.getElementById("trial-open");
const trialResult = document.getElementById("trial-result");
trialButton.addEventListener("click", async () => {
  trialButton.disabled = true;
  trialResult.hidden = false;
  trialResult.replaceChildren();
  const note = document.createElement("p");
  note.textContent = "Đang tạo key dùng thử…";
  trialResult.append(note);
  try {
    const response = await fetch("/api/shop/trial", { method: "POST" });
    const data = await response.json().catch(() => ({}));
    if (!response.ok) {
      note.textContent = response.status === 409
        ? "Hiện không còn máy trống để chơi thử — quay lại sau hoặc mua key để được ưu tiên nhé."
        : response.status === 429
          ? (data.error?.includes("already") ? "Bạn đã dùng thử hôm nay rồi — quay lại ngày mai hoặc mua key chơi tiếp nhé." : "Đang có nhiều người chơi thử — thử lại sau ít phút.")
          : "Chưa tạo được key dùng thử lúc này — thử lại sau.";
      trialButton.disabled = false;
      return;
    }
    note.textContent = `Key dùng thử 30 phút của bạn: `;
    const code = document.createElement("code");
    code.textContent = data.key;
    const play = document.createElement("a");
    play.href = `/#k=${encodeURIComponent(data.key.replace(/-/g, ""))}`;
    play.textContent = "Vào chơi ngay";
    trialResult.append(code, document.createElement("br"), play);
  } catch {
    note.textContent = "Không tạo được key dùng thử — kiểm tra mạng rồi thử lại.";
    trialButton.disabled = false;
  }
});

// --- Key recovery by order id (the code in the bank transfer
// note or the PayPal receipt).
const findKeyForm = document.getElementById("find-key-form");
const findKeyInput = document.getElementById("find-key-input");
const findKeyResult = document.getElementById("find-key-result");
findKeyForm.addEventListener("submit", async (event) => {
  event.preventDefault();
  const code = findKeyInput.value.trim();
  if (!code) return;
  findKeyResult.hidden = false;
  findKeyResult.replaceChildren();
  const note = document.createElement("p");
  note.textContent = "Đang tìm…";
  findKeyResult.append(note);
  try {
    const response = await fetch("/api/shop/find-key", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ code }),
    });
    const data = await response.json().catch(() => ({}));
    if (!response.ok) {
      note.textContent = response.status === 429
        ? "Thử sai quá nhiều lần — chờ ít phút rồi thử lại."
        : "Không tìm thấy đơn này — kiểm tra lại mã trong nội dung chuyển khoản.";
      return;
    }
    if (data.status === "paid" && data.key) {
      note.textContent = data.renewal ? "Đơn gia hạn đã xong — key của bạn vẫn là: " : "Key của bạn: ";
      const codeEl = document.createElement("code");
      codeEl.textContent = data.key;
      const play = document.createElement("a");
      play.href = `/#k=${encodeURIComponent(data.key.replace(/-/g, ""))}`;
      play.textContent = "Vào chơi ngay";
      findKeyResult.append(codeEl, document.createElement("br"), play);
    } else if (data.status === "pending") {
      note.textContent = "Đơn này chưa thanh toán xong — trả xong quay lại đây tìm tiếp nhé.";
    } else {
      note.textContent = "Đơn này đã hết hạn mà chưa thanh toán — tạo đơn mới để mua nhé.";
    }
  } catch {
    note.textContent = "Không tìm được lúc này — thử lại sau.";
  }
});

// --- Waitlist for sold-out moments.
const waitlistJoin = document.getElementById("waitlist-join");
const waitlistContact = document.getElementById("waitlist-contact");
const waitlistHint = document.getElementById("waitlist-hint");
waitlistJoin.addEventListener("click", async () => {
  const contact = waitlistContact.value.trim();
  if (contact.length < 3) {
    waitlistHint.textContent = "Nhập số điện thoại hoặc Zalo trước đã.";
    return;
  }
  waitlistJoin.disabled = true;
  try {
    const response = await fetch("/api/shop/waitlist", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ contact }),
    });
    waitlistHint.textContent = response.ok
      ? "Đã ghi vào danh sách chờ — có máy trống shop sẽ nhắn bạn ngay."
      : "Không đăng ký được, thử lại sau.";
  } catch {
    waitlistHint.textContent = "Không đăng ký được, thử lại sau.";
  }
  waitlistJoin.disabled = false;
});

// A "gia hạn" link from the control page lands here with the key
// in the hash: open the renewal flow with it filled and checked.
if (location.hash.startsWith("#renew=")) {
  const prefill = decodeURIComponent(location.hash.slice("#renew=".length));
  history.replaceState(null, "", location.pathname);
  if (prefill) openRenew(prefill);
}
