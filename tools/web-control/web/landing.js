"use strict";

// The landing page sells; the shop page transacts. Every number and
// price here comes from the same /api/status payload the shop uses,
// so the two pages can never disagree.
function fmtVND(amount) {
  return `${Math.round(amount).toLocaleString("vi-VN")}đ`;
}

async function load() {
  try {
    const response = await fetch("/api/status");
    if (!response.ok) return;
    const data = await response.json();
    const shop = data.shop ?? {};
    const regions = data.regions ?? [];
    const set = (id, value) => {
      const el = document.getElementById(id);
      if (el) el.textContent = value;
    };
    set("stat-total", String(regions.length));
    set("stat-free", String(regions.filter((r) => r.state === "free").length));
    const amounts = (shop.packages ?? []).map((p) => p.amount).filter((a) => Number.isFinite(a) && a > 0);
    set("stat-price", amounts.length ? fmtVND(Math.min(...amounts)) : "—");
    set("stat-host", data.hostOnline ? "Đang mở" : "Mất kết nối");

    const cards = document.getElementById("pricing-cards");
    const packages = shop.packages ?? [];
    if (!packages.length) {
      cards.replaceChildren();
      const note = document.createElement("p");
      note.className = "muted";
      note.textContent = "Bảng giá đang cập nhật — nhắn Zalo 0995351863 để mua key trực tiếp.";
      cards.append(note);
      return;
    }
    cards.replaceChildren();
    for (const pkg of packages) {
      const card = document.createElement("div");
      card.className = "price-card";
      const label = document.createElement("span");
      label.className = "pkg-label";
      label.textContent = pkg.label;
      const price = document.createElement("span");
      price.className = "pkg-price";
      price.textContent = pkg.amountText ?? fmtVND(pkg.amount ?? 0);
      const meta = document.createElement("span");
      meta.className = "pkg-meta";
      meta.textContent = (pkg.machines ?? 1) > 1
        ? `Thuê ${pkg.machines} máy cùng lúc`
        : "Thuê 1 máy" + (pkg.usdText ? ` · hoặc ${pkg.usdText} qua PayPal` : "");
      card.append(label, price, meta);
      if (pkg.window) {
        const window = document.createElement("span");
        window.className = "pkg-window";
        window.textContent = `⏰ Chỉ dùng trong khung ${pkg.window.replace("-", "h–")}h`;
        card.append(window);
      }
      const cta = document.createElement("a");
      cta.className = "button";
      cta.href = "/status#buy";
      cta.textContent = "Thuê ngay";
      card.append(cta);
      cards.append(card);
    }
  } catch { /* keep the placeholders */ }
}

load();
