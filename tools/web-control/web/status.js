"use strict";

const machinesList = document.getElementById("machines");
const machinesEmpty = document.getElementById("machines-empty");
const hostNote = document.getElementById("host-note");
const buyCard = document.getElementById("buy-card");
const shopTitle = document.getElementById("shop-title");
const shopPrices = document.getElementById("shop-prices");
const shopContact = document.getElementById("shop-contact");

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
      const dot = document.createElement("span");
      dot.className = "dot";
      dot.dataset.state = region.state;
      const text = document.createElement("span");
      const name = document.createElement("span");
      name.className = "machine-name";
      name.textContent = `${region.name ? `${region.name} · ` : ""}Vùng ${region.region}`;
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
