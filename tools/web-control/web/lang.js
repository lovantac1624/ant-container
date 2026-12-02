"use strict";

// VI/EN switch for the buyer pages. Vietnamese is the source
// language: pages are written in Vietnamese, static elements carry
// data-i18n keys, and each page ships a dictionary (window.I18N_EN)
// mapping the Vietnamese source string to its English text.
// Dynamic strings go through t(). The choice persists in
// localStorage; switching reloads the page, so every string is
// rendered exactly once, in the chosen language.
let antLang = "vi";
try { antLang = localStorage.getItem("ant-lang") === "en" ? "en" : "vi"; } catch { /* storage unavailable */ }

function t(source, ...args) {
  let text = antLang === "en" ? (window.I18N_EN?.[source] ?? source) : source;
  args.forEach((arg, i) => { text = text.replaceAll(`{${i}}`, String(arg)); });
  return text;
}

function antLocale() { return antLang === "en" ? "en-GB" : "vi-VN"; }

// fmtUnit renders "3 ngày" / "3 days" (and "1 giờ" / "1 hour").
function fmtUnit(n, viWord, enWord) {
  return antLang === "en" ? `${n} ${enWord}${n === 1 ? "" : "s"}` : `${n} ${viWord}`;
}

function applyStaticI18n() {
  if (antLang !== "en") return;
  document.documentElement.lang = "en";
  for (const el of document.querySelectorAll("[data-i18n]")) {
    const en = window.I18N_EN?.[el.dataset.i18n];
    if (en) el.textContent = en;
  }
  for (const el of document.querySelectorAll("[data-i18n-html]")) {
    const en = window.I18N_HTML_EN?.[el.dataset.i18nHtml];
    if (en) el.innerHTML = en;
  }
  for (const el of document.querySelectorAll("[data-i18n-ph]")) {
    const en = window.I18N_EN?.[el.dataset.i18nPh];
    if (en) el.placeholder = en;
  }
  for (const el of document.querySelectorAll("[data-i18n-aria]")) {
    const en = window.I18N_EN?.[el.dataset.i18nAria];
    if (en) el.setAttribute("aria-label", en);
  }
  for (const el of document.querySelectorAll("[data-i18n-alt]")) {
    const en = window.I18N_EN?.[el.dataset.i18nAlt];
    if (en) el.alt = en;
  }
}

document.addEventListener("DOMContentLoaded", () => {
  applyStaticI18n();
  const toggle = document.getElementById("lang-toggle");
  if (toggle) {
    toggle.textContent = antLang === "en" ? "VI" : "EN";
    toggle.addEventListener("click", () => {
      try { localStorage.setItem("ant-lang", antLang === "en" ? "vi" : "en"); } catch { /* storage unavailable */ }
      location.reload();
    });
  }
});
