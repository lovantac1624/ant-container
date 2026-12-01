"use strict";

const machinesList = document.getElementById("machines");
const machinesEmpty = document.getElementById("machines-empty");
const hostNote = document.getElementById("host-note");
const buyCard = document.getElementById("buy-card");
const shopTitle = document.getElementById("shop-title");
const shopPrices = document.getElementById("shop-prices");
const shopContact = document.getElementById("shop-contact");
const shopMachine = document.getElementById("shop-machine");

// The machine a prospective buyer tapped: tiles are re-rendered on
// every refresh, so the selection is kept here and re-applied.
let selectedMachine = null;

function chooseMachine(region) {
  selectedMachine = region;
  for (const item of machinesList.children) {
    item.dataset.selected = Number(item.dataset.region) === region.region ? "true" : "false";
  }
  shopMachine.hidden = false;
  shopMachine.textContent =
    `Bạn đang chọn: ${region.name ? `${region.name} · ` : ""}Máy ${region.region}` +
    ` — khi liên hệ mua key, nhắn kèm "Máy ${region.region}" để được cấp key đúng máy.`;
  buyCard.hidden = false;
  buyCard.scrollIntoView({ behavior: "smooth", block: "start" });
}

const STATE_LABEL = { free: "Đang trống — thuê là chơi ngay", busy: "Đang có người chơi", off: "Đang tắt — mua key vẫn mở từ xa được" };

async function refresh() {
  try {
    const response = await fetch("/api/status");
    if (!response.ok) return;
    const data = await response.json();
    const shop = data.shop ?? {};
    if (shop.title) shopTitle.textContent = shop.title;
    if (shop.contact || shop.prices) {
      buyCard.hidden = false;
      shopPrices.textContent = shop.prices ?? "";
      shopPrices.hidden = !shop.prices;
      if (shop.contact) {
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
    }
    hostNote.textContent = data.hostOnline
      ? "Máy đang tắt vẫn mở từ xa được ngay sau khi bạn nhập key."
      : "";
    machinesList.replaceChildren();
    machinesEmpty.hidden = (data.regions ?? []).length > 0;
    for (const region of data.regions ?? []) {
      const item = document.createElement("li");
      item.dataset.region = region.region;
      if (selectedMachine?.region === region.region) item.dataset.selected = "true";
      item.addEventListener("click", () => chooseMachine(region));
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
