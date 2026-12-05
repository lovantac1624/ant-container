"use strict";

const video = document.getElementById("video");
const frameImage = document.getElementById("frame");
const display = document.getElementById("display");
const status = document.getElementById("status");
const notice = document.getElementById("notice");
const back = document.getElementById("back");
const disconnect = document.getElementById("disconnect");
const xepGach = document.getElementById("xep-gach");
const xepGachToggle = document.getElementById("xep-gach-toggle");
const xepGachStatus = document.getElementById("xep-gach-status");
const autoMate = document.getElementById("automate");
const autoMateToggle = document.getElementById("automate-toggle");
const autoMateStatus = document.getElementById("automate-status");
const autoMateModal = document.getElementById("automate-modal");
const autoMateMacroName = document.getElementById("automate-macro-name");
const autoMateFields = document.getElementById("automate-fields");
const autoMateFixed = document.getElementById("automate-fixed");
const autoMateCancel = document.getElementById("automate-cancel");
const autoMateRun = document.getElementById("automate-run");
const join = document.getElementById("join");
const joinForm = document.getElementById("join-form");
const joinCode = document.getElementById("join-code");
const joinError = document.getElementById("join-error");
const joinSubmit = document.getElementById("join-submit");
const keyTime = document.getElementById("keytime");
const keyRenew = document.getElementById("keyrenew");
const keyRenewLink = document.getElementById("keyrenew-link");
const reportButton = document.getElementById("report");
const workspaceEl = document.getElementById("workspace");
const machinesEl = document.getElementById("machines");
const machineTabs = document.getElementById("machine-tabs");
const stage = document.getElementById("stage");
const modeListButton = document.getElementById("mode-list");
const modeGridButton = document.getElementById("mode-grid");
const hubDisconnect = document.getElementById("hub-disconnect");
const hubFullscreen = document.getElementById("hub-fullscreen");
const fullscreenButton = document.getElementById("fullscreen");
const fsMenu = document.getElementById("fs-menu");
const controlsEl = document.querySelector(".controls");
const openPrompt = document.getElementById("open-prompt");
const openText = document.getElementById("open-text");
const openButton = document.getElementById("open-button");
const openError = document.getElementById("open-error");
let { id, key, code, k, region, host, embed, assign } = Object.fromEntries(new URLSearchParams(location.hash.slice(1)));
// Embedded pages are the tiles of the multi-machine hub: the same control
// page claimed for one specific region of a multi-region key, without the
// page chrome and without ever entering hub mode itself.
const embedded = embed === "1";
if (embedded) document.body.classList.add("embed");
// Standing-room state: set when this page claimed a room by access code.
let roomCode, activeController;
// Customer-key state: set when this page claimed a region with a bought key.
let customerKey, keyExpiresAt = 0, keyTimer, keyEndTimer, keyRegion = 0, keyHost = "";
// Multi-machine hub state (top-level page only): one key, several regions,
// shown one at a time (list) or all at once (grid) via embedded tiles.
let hub = null;
let aborter = new AbortController();
let userEnded = false;
let reconnectAttempts = 0;
// reconnectDeadline bounds a drop's whole re-claim sequence: the
// phone's standing retry backs off up to a minute between attempts,
// so a viewer dropped mid-rotation needs minutes, not the handful of
// quick retries that used to strand buyers on the join form. A valid
// key/code never counts toward the server's guess lockout, so
// waiting is safe; the deadline only stops a room that never comes
// back from retrying forever.
let reconnectDeadline = 0;
const RECONNECT_BUDGET_MS = 180_000;

function markEstablished() {
  reconnectAttempts = 0;
  reconnectDeadline = 0;
}

let reconnectTimer;
let peer, control, moves, pointer, latestMove, moveFrame, expiryTimer, disconnectTimer;
let usingHTTPS = false, usingStream = false, frameURL, frameWidth = 0, frameHeight = 0;
let ended = false;
let xepGachState, xepGachPending, xepGachIntent, xepGachPosting, xepGachError, xepGachTimer;
let xepGachRevision = 0;
let xepGachGeneration = 0;
let xepGachBound = false;
let autoMateState, autoMatePending, autoMateIntent, autoMatePosting, autoMateError, autoMateTimer;
let autoMateRevision = 0;
let autoMateGeneration = 0;
let autoMateBound = false;
let autoMateMacro, autoMateSchemaVars;
const AUTOMATE_EDITABLE = ["STRING", "NUMBER", "BOOLEAN", "DROPDOWN"];

function setStatus(state, message) {
  status.dataset.state = state;
  status.textContent = message;
}

function refreshControls() {
  const ready = !ended && control?.readyState === "open" && (usingHTTPS || peer?.connectionState === "connected");
  const hasPicture = usingHTTPS ? frameWidth > 0 : video.videoWidth > 0;
  // Media and control are flowing: that is ground truth even when the ICE
  // state flaps to "disconnected" on relay paths, so cancel any pending
  // disconnect countdown instead of tearing down a working session.
  if (!ended && control?.readyState === "open" && hasPicture) clearTimeout(disconnectTimer);
  back.disabled = !ready || !hasPicture;
  display.dataset.controlling = String(ready && hasPicture);
  renderXepGach();
  renderAutoMate();
  if (ready) {
    setStatus("connected", usingStream ? t("Đang điều khiển · Luồng trực tiếp")
      : usingHTTPS ? t("Đang điều khiển qua HTTPS") : t("Đang điều khiển"));
    notice.hidden = hasPicture;
    sendQuality();
    if (embedded) window.parent?.postMessage({ antReady: true }, location.origin);
  }
}

function end(message) {
  if (ended) return;
  cancelPointer();
  ended = true;
  if ((roomCode || customerKey) && id && activeController) {
    // Free the standing room's controller slot so the next visit can claim it;
    // the room itself stays alive on the phone. keepalive lets this finish
    // even when end() runs from pagehide.
    fetch(`/api/sessions/${id}/viewer`, {
      method: "DELETE", headers: { Authorization: `Bearer ${activeController}` }, keepalive: true,
    }).catch(() => {});
  }
  aborter.abort();
  clearTimeout(expiryTimer);
  clearTimeout(disconnectTimer);
  clearInterval(keyTimer);
  clearTimeout(keyEndTimer);
  keyTime.hidden = true;
  clearTimeout(xepGachTimer);
  clearTimeout(autoMateTimer);
  autoMateModal.hidden = true;
  clearTimeout(reconnectTimer);
  xepGachGeneration++;
  autoMateGeneration++;
  control?.close();
  peer?.close();
  control = undefined;
  moves = undefined;
  peer = undefined;
  video.srcObject = null;
  if (frameURL) URL.revokeObjectURL(frameURL);
  frameImage.removeAttribute("src");
  back.disabled = true;
  disconnect.disabled = true;
  display.dataset.controlling = "false";
  renderXepGach();
  renderAutoMate();
  setStatus("ended", t("Đã ngắt kết nối"));
  notice.textContent = message;
  notice.hidden = false;
  if ((roomCode || customerKey) && !userEnded) {
    // Standing room: the phone keeps the room alive and rotates to a fresh
    // session whenever an attempt dies, so re-claim by code and carry on
    // instead of leaving the viewer stranded on a dead session id.
    // Embedded tiles skip the give-up branch entirely; the standalone
    // page retries until its reconnect budget runs out (see
    // RECONNECT_BUDGET_MS), because the phone may need a minute or
    // more to rotate a fresh session after a drop.
    if (!embedded) {
      if (!reconnectDeadline) reconnectDeadline = Date.now() + RECONNECT_BUDGET_MS;
      if (Date.now() >= reconnectDeadline) {
        markEstablished();
        setStatus("waiting", t("Nhập mã truy cập để kết nối"));
        notice.textContent = t("Không tự kết nối lại được. Kiểm tra máy còn đang chia sẻ rồi nhập lại mã ở ô phía trên.");
        join.hidden = false;
        try { joinCode.value = customerKey ?? localStorage.getItem("ant-room-code") ?? ""; } catch { /* storage unavailable */ }
        joinCode.focus();
        return;
      }
    }
    const delay = Math.min(30_000, 2_500 * 2 ** reconnectAttempts);
    reconnectAttempts++;
    setStatus("waiting", t("Đang nối lại…"));
    notice.textContent = t("{0} Đang tự kết nối lại…", message);
    disconnect.disabled = false;
    reconnectTimer = setTimeout(() => {
      if (userEnded || !ended) return;
      ended = false;
      aborter = new AbortController();
      const reclaim = customerKey ? claimByKey(customerKey, keyRegion, { host: keyHost }) : claimByCode(roomCode);
      reclaim.catch(error => {
        if (error.keyDead) {
          // A lapsed key never comes back by retrying: stop for good.
          customerKey = null;
          if (!ended) end(error.message);
          return;
        }
        if (!ended) end(error.message || t("Không kết nối lại được."));
      });
    }, delay);
  }
}

async function signal(path, token, data) {
  const headers = { Authorization: `Bearer ${token}` };
  if (data) headers["Content-Type"] = "application/json";
  const response = await fetch(`/api/sessions/${id}/${path}`, {
    method: data ? "POST" : "GET", headers, body: data && JSON.stringify(data), signal: aborter.signal,
  });
  if (response.status === 409) throw new Error(t("Liên kết này đã được dùng. Tạo phiên mới trong Ant Container."));
  if (response.status === 404) throw new Error(t("Phiên đã hết hạn hoặc đã dừng. Tạo liên kết mới trong Ant Container."));
  if (!response.ok) throw new Error(t("Không trao đổi được thông tin kết nối."));
  return response.status === 204 ? null : response.json();
}

function renderXepGach() {
  if (xepGach.hidden) return;
  const pending = xepGachPosting || xepGachPending;
  const available = xepGachState === "on" || xepGachState === "off";
  const disabled = display.dataset.controlling !== "true" || !available || Boolean(pending);
  if (xepGachToggle.disabled !== disabled) xepGachToggle.disabled = disabled;
  const buttonLabel = xepGachState === "on" ? t("Tắt Auto Xếp Gạch") : t("Bật Auto Xếp Gạch");
  if (xepGachToggle.textContent !== buttonLabel) xepGachToggle.textContent = buttonLabel;
  const state = ended ? "unavailable" : xepGachState;
  const active = state === "on" && !pending ? "on" : "";
  if (xepGachStatus.dataset.state !== active) xepGachStatus.dataset.state = active;
  const label = { on: t("Đang chạy"), off: t("Đã tắt"), unavailable: t("Chưa sẵn sàng") };
  const message = ended ? t("Đã ngắt kết nối") : pending ? t("Đang gửi lệnh…")
    : xepGachError || label[state] || t("Đang đọc trạng thái…");
  if (xepGachStatus.textContent !== message) xepGachStatus.textContent = message;
}

function applyXepGachStatus(report) {
  if (report.state !== xepGachState) xepGachError = undefined;
  xepGachState = report.state;
  xepGachPending = report.pending;
  if (!report.pending && xepGachIntent !== undefined) {
    if (report.state !== (xepGachIntent ? "on" : "off")) {
      xepGachError = xepGachIntent ? t("Chưa bật được Auto") : t("Chưa tắt được Auto");
    }
    xepGachIntent = undefined;
  }
  renderXepGach();
}

function watchXepGach() {
  xepGach.hidden = false;
  renderXepGach();
  // The toggle listener is bound once and always uses the current session's
  // controller token, so standing-room reconnects can safely re-enter here.
  if (!xepGachBound) {
    xepGachBound = true;
    xepGachToggle.addEventListener("click", async () => {
      if (xepGachToggle.disabled) return;
      xepGachRevision++;
      xepGachIntent = xepGachState !== "on";
      xepGachError = undefined;
      xepGachPosting = true;
      renderXepGach();
      try {
        const report = await signal("xep-gach", activeController, { enabled: xepGachIntent });
        if (!ended) applyXepGachStatus(report);
      } catch {
        if (!ended) xepGachError = t("Không gửi được lệnh Auto. Thử lại.");
        xepGachIntent = undefined;
      } finally {
        xepGachPosting = false;
        renderXepGach();
      }
    });
  }
  async function poll() {
    const revision = xepGachRevision;
    const generation = xepGachGeneration;
    if (!xepGachPosting && !ended) {
      try {
        const report = await signal("xep-gach", activeController);
        if (!ended && revision === xepGachRevision) applyXepGachStatus(report);
      } catch {
        if (!ended && revision === xepGachRevision) {
          applyXepGachStatus({ state: "unavailable", pending: false });
        }
      }
    }
    if (!ended && generation === xepGachGeneration) xepGachTimer = setTimeout(poll, 750);
  }
  poll();
}

function autoMateIsActiveState(state) {
  return state === "on" || state === "queued";
}

function renderAutoMate() {
  if (autoMate.hidden) return;
  const pending = autoMatePosting || autoMatePending;
  const available = autoMateState === "on" || autoMateState === "off" || autoMateState === "queued";
  const disabled = display.dataset.controlling !== "true" || !available || Boolean(pending);
  if (autoMateToggle.disabled !== disabled) autoMateToggle.disabled = disabled;
  const buttonLabel = autoMateIsActiveState(autoMateState) ? t("🤖 Tắt AutoMate") : t("🤖 Bật AutoMate");
  if (autoMateToggle.textContent !== buttonLabel) autoMateToggle.textContent = buttonLabel;
  const state = ended ? "unavailable" : autoMateState;
  const active = !pending && autoMateIsActiveState(state) ? state : "";
  if (autoMateStatus.dataset.state !== active) autoMateStatus.dataset.state = active;
  if (autoMateToggle.dataset.state !== active) autoMateToggle.dataset.state = active;
  const title = state === "unassigned" ? t("Máy chưa được gán macro")
    : state === "unavailable" || state === undefined ? t("AutoMate không khả dụng") : "";
  if (autoMateToggle.title !== title) autoMateToggle.title = title;
  const label = { on: t("Đang chạy"), queued: t("Đang chờ slot trống"), off: t("Đã tắt"),
    unassigned: t("Máy chưa được gán macro"), unavailable: t("AutoMate không khả dụng") };
  const message = ended ? t("Đã ngắt kết nối") : pending ? t("Đang gửi lệnh…")
    : autoMateError || label[state] || t("Đang đọc trạng thái…");
  if (autoMateStatus.textContent !== message) autoMateStatus.textContent = message;
}

function applyAutoMateStatus(report) {
  if (report.state !== autoMateState) autoMateError = undefined;
  if (typeof report.macroName === "string") autoMateMacro = report.macroName;
  if (Array.isArray(report.variables)) autoMateSchemaVars = report.variables;
  autoMateState = report.state;
  autoMatePending = report.pending;
  if (!report.pending && autoMateIntent !== undefined) {
    if (autoMateIsActiveState(report.state) !== autoMateIntent) {
      autoMateError = autoMateIntent ? t("Chưa bật được AutoMate") : t("Chưa tắt được AutoMate");
    }
    autoMateIntent = undefined;
  }
  renderAutoMate();
}

async function sendAutoMate(enabled, variables) {
  autoMateRevision++;
  autoMateIntent = enabled;
  autoMateError = undefined;
  autoMatePosting = true;
  renderAutoMate();
  try {
    const payload = variables ? { enabled, variables } : { enabled };
    const report = await signal("automate", activeController, payload);
    if (!ended) applyAutoMateStatus(report);
  } catch {
    if (!ended) autoMateError = t("Không gửi được lệnh AutoMate. Thử lại.");
    autoMateIntent = undefined;
  } finally {
    autoMatePosting = false;
    renderAutoMate();
  }
}

function openAutoMateForm(editable) {
  autoMateMacroName.textContent = autoMateMacro || "AutoMate";
  autoMateFields.replaceChildren();
  for (const variable of editable) {
    const wrap = document.createElement("div");
    wrap.className = "am-field";
    const label = document.createElement("label");
    label.textContent = variable.name;
    if (variable.group) {
      const group = document.createElement("span");
      group.className = "am-group";
      group.textContent = ` · ${variable.group}`;
      label.append(group);
    }
    let field;
    if (variable.type === "BOOLEAN") {
      wrap.classList.add("am-check");
      field = document.createElement("input");
      field.type = "checkbox";
      field.checked = String(variable.initialValue).toLowerCase() === "true";
      wrap.append(field, label);
    } else if (variable.type === "DROPDOWN") {
      field = document.createElement("select");
      for (const option of variable.options || []) {
        const entry = document.createElement("option");
        entry.value = option;
        entry.textContent = option;
        entry.selected = option === variable.initialValue;
        field.append(entry);
      }
      wrap.append(label, field);
    } else {
      field = document.createElement("input");
      field.type = variable.type === "NUMBER" ? "number" : "text";
      field.value = variable.initialValue ?? "";
      wrap.append(label, field);
    }
    field.dataset.amName = variable.name;
    autoMateFields.append(wrap);
  }
  const fixed = (autoMateSchemaVars || []).filter(v => !AUTOMATE_EDITABLE.includes(v.type));
  autoMateFixed.hidden = !fixed.length;
  if (fixed.length) {
    autoMateFixed.textContent = t("Giữ nguyên theo macro: {0}", fixed.map(v => v.name).join(", "));
  }
  autoMateModal.hidden = false;
}

function watchAutoMate() {
  autoMate.hidden = false;
  renderAutoMate();
  // Bound once, like the Xep Gach toggle: reconnects re-enter safely.
  if (!autoMateBound) {
    autoMateBound = true;
    autoMateToggle.addEventListener("click", () => {
      if (autoMateToggle.disabled) return;
      if (autoMateIsActiveState(autoMateState)) {
        sendAutoMate(false);
        return;
      }
      // A macro with editable variables is configured first (the Run
      // Macro screen's step): the form is prefilled with the authored
      // defaults. COORDINATE/TABLE/OBJECT variables keep the macro's
      // stored value and never block the form.
      const editable = (autoMateSchemaVars || []).filter(v => AUTOMATE_EDITABLE.includes(v.type));
      if (editable.length) openAutoMateForm(editable);
      else sendAutoMate(true);
    });
    autoMateCancel.addEventListener("click", () => { autoMateModal.hidden = true; });
    autoMateModal.addEventListener("click", event => {
      if (event.target === autoMateModal) autoMateModal.hidden = true;
    });
    document.addEventListener("keydown", event => {
      if (event.key === "Escape") autoMateModal.hidden = true;
    });
    autoMateRun.addEventListener("click", () => {
      const variables = {};
      for (const field of autoMateFields.querySelectorAll("[data-am-name]")) {
        variables[field.dataset.amName] = field.type === "checkbox"
          ? String(field.checked) : field.value;
      }
      autoMateModal.hidden = true;
      sendAutoMate(true, variables);
    });
  }
  async function poll() {
    const revision = autoMateRevision;
    const generation = autoMateGeneration;
    if (!autoMatePosting && !ended) {
      try {
        const report = await signal("automate", activeController);
        if (!ended && revision === autoMateRevision) applyAutoMateStatus(report);
      } catch {
        if (!ended && revision === autoMateRevision) {
          applyAutoMateStatus({ state: "unavailable", pending: false });
        }
      }
    }
    if (!ended && generation === autoMateGeneration) autoMateTimer = setTimeout(poll, 750);
  }
  poll();
}

async function useHttpsRelay(controller) {
  prepareHttpsPicture();
  const route = `/api/sessions/${id}`;
  const headers = { Authorization: `Bearer ${controller}` };
  const queue = [];
  let sending = false;
  let sequence = "0";

  async function sendPending() {
    if (sending) return;
    sending = true;
    try {
      while (queue.length && !ended) {
        // Batches are byte-bounded, not just packet-bounded: text
        // packets vary in length and the relay caps a whole input
        // post well under its per-message limit.
        const parts = [];
        let bytes = 0;
        while (queue.length && parts.length < 24 && bytes + queue[0].byteLength <= 500) {
          const packet = queue.shift();
          parts.push(packet);
          bytes += packet.byteLength;
        }
        const batch = new Blob(parts, { type: "application/octet-stream" });
        const response = await fetch(`${route}/input`, {
          method: "POST", headers, body: batch, signal: aborter.signal,
        });
        if (!response.ok) throw new Error(t("Không gửi được thao tác qua HTTPS."));
      }
    } catch (error) {
      if (!ended) end(error.message);
    } finally {
      sending = false;
    }
  }

  control = {
    readyState: "connecting",
    get bufferedAmount() { return queue.length * 9; },
    send(packet) {
      const last = queue.at(-1);
      if (last && new DataView(last).getUint8(0) === 1 && new DataView(packet).getUint8(0) === 1) {
        queue[queue.length - 1] = packet;
      } else {
        if (queue.length >= 48) throw new Error(t("Hàng đợi thao tác đã đầy."));
        queue.push(packet);
      }
      sendPending();
    },
    close() {
      if (!ended) {
        end(t("Kênh điều khiển qua HTTPS đã đóng."));
        return;
      }
      if (this.readyState === "closed") return;
      this.readyState = "closed";
      fetch(`${route}/viewer`, { method: "DELETE", headers, keepalive: true }).catch(() => {});
    },
  };

  while (!ended) {
    const response = await fetch(`${route}/frame?after=${sequence}`, { headers, signal: aborter.signal });
    if (response.status === 204) continue;
    if (response.status === 404) throw new Error(t("Phiên điều khiển đã dừng hoặc hết hạn."));
    if (!response.ok) throw new Error(t("Không nhận được khung hình qua HTTPS."));
    sequence = response.headers.get("X-Ant-Frame") ?? "";
    if (!/^\d+$/.test(sequence)) throw new Error(t("Máy chủ trả số khung hình không hợp lệ."));
    const blob = await response.blob();
    if (ended) return;
    await drawHttpsFrame(blob);
    if (ended) return;
    markEstablished(); // Established: frames are flowing.
    control.readyState = "open";
    refreshControls();
  }
}

function prepareHttpsPicture() {
  usingHTTPS = true;
  frameImage.hidden = false;
  video.hidden = true;
  setStatus("waiting", t("Đang nhận hình qua HTTPS"));
}

async function drawHttpsFrame(blob) {
  if (frameURL) URL.revokeObjectURL(frameURL);
  frameURL = URL.createObjectURL(blob);
  frameImage.src = frameURL;
  await frameImage.decode();
  if (!ended) {
    frameWidth = frameImage.naturalWidth;
    frameHeight = frameImage.naturalHeight;
  }
}

async function startHttpsSocket(controller) {
  const url = new URL(`/api/sessions/${id}/stream`, location.origin);
  url.protocol = url.protocol === "https:" ? "wss:" : "ws:";
  const socket = new WebSocket(url, ["ant-web-v1", `ant-auth.${controller}`]);
  const opened = await new Promise(resolve => {
    function finish(success) {
      clearTimeout(timer);
      socket.removeEventListener("open", onOpen);
      socket.removeEventListener("close", onClose);
      aborter.signal.removeEventListener("abort", onClose);
      if (!success) socket.close();
      resolve(success);
    }
    function onOpen() { finish(true); }
    function onClose() { finish(false); }
    const timer = setTimeout(onClose, 5_000);
    socket.addEventListener("open", onOpen);
    socket.addEventListener("close", onClose);
    aborter.signal.addEventListener("abort", onClose, { once: true });
  });
  if (!opened || ended) return false;

  usingStream = true;
  prepareHttpsPicture();
  control = {
    get readyState() { return socket.readyState === WebSocket.OPEN ? "open" : "closed"; },
    get bufferedAmount() { return socket.bufferedAmount; },
    send(packet) { socket.send(packet); },
    close() { socket.close(); },
  };
  let pendingFrame;
  let drawing = false;
  socket.addEventListener("close", () => end(t("Kênh hình và thao tác qua HTTPS đã đóng.")));
  socket.addEventListener("message", async ({data}) => {
    if (ended || !(data instanceof Blob)) return;
    pendingFrame = data;
    if (drawing) return;
    drawing = true;
    try {
      while (pendingFrame && !ended) {
        const newest = pendingFrame;
        pendingFrame = undefined;
        await drawHttpsFrame(newest);
        refreshControls();
      }
    } catch {
      if (!ended) end(t("Không hiển thị được khung hình từ Ant Container."));
    } finally {
      drawing = false;
    }
  });
  return true;
}

function controllerToken() {
  return btoa(String.fromCharCode(...crypto.getRandomValues(new Uint8Array(32))))
    .replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

function waitForGathering(connection) {
  if (connection.iceGatheringState === "complete") return Promise.resolve();
  return new Promise((resolve, reject) => {
    function finish(error) {
      clearTimeout(timer);
      connection.removeEventListener("icegatheringstatechange", changed);
      aborter.signal.removeEventListener("abort", aborted);
      if (error) reject(error); else resolve();
    }
    function changed() { if (connection.iceGatheringState === "complete") finish(); }
    function aborted() { finish(new Error(t("Phiên đã dừng."))); }
    const timer = setTimeout(() => finish(new Error(t("Không tìm được đường kết nối. Kiểm tra cấu hình ICE/TURN."))), 15_000);
    connection.addEventListener("icegatheringstatechange", changed);
    aborter.signal.addEventListener("abort", aborted, { once: true });
    changed();
  });
}

async function connect() {
  if (embedded) {
    // A hub tile: claim exactly the region it was created for (or fall back
    // to the key's only region), retrying through offline gaps and through
    // the brief slot handover when the hub switches machines.
    history.replaceState(null, "", location.pathname);
    if (k) {
      await claimEmbeddedKey(k.toUpperCase().replace(/[\s-]/g, ""));
      // An assignment tile asked the server for a fresh machine; tell
      // the hub which one it got so the tile is adopted as that
      // machine's tile instead of being replaced by a second claim.
      if (assign === "1" && keyRegion) {
        window.parent?.postMessage({ antAssigned: `${keyHost || "main"}:${keyRegion}` }, location.origin);
      }
      return;
    }
    if (code) {
      await claimByCode(code);
      return;
    }
    end(t("Liên kết máy không hợp lệ."));
    return;
  }
  if (/^[\w-]{22}$/.test(id ?? "") && /^[\w-]{43}$/.test(key ?? "")) {
    history.replaceState(null, "", location.pathname);
    disconnect.disabled = false;
    const controller = controllerToken();
    const session = await signal("claim", key, { controller });
    await enterSession(session, controller, false);
    return;
  }
  if (id || key) {
    end(t("Mở liên kết điều khiển được tạo từ Ant Container."));
    return;
  }
  if (k) {
    // Direct customer link (/#k=<key>): enter straight away; fall back to
    // the form, prefilled with the key, when the region is not live yet.
    try {
      await enterWithKey(k.toUpperCase().replace(/[\s-]/g, ""));
      history.replaceState(null, "", location.pathname);
      return;
    } catch (error) {
      showJoinForm();
      joinCode.value = k;
      joinError.textContent = error.message;
      return;
    }
  }
  if (code) {
    // Direct region link (the Windows launcher prints one per region): enter
    // straight away, waiting through the room's offline gaps (rotation,
    // drain) like the join form does; fall back to the code form only
    // when the room stays down.
    try {
      const waitDeadline = Date.now() + 90_000;
      for (;;) {
        try {
          await claimByCode(code);
          break;
        } catch (error) {
          if (!error.offline || Date.now() >= waitDeadline) throw error;
          setStatus("waiting", t("Đang chờ máy trực tuyến…"));
          notice.textContent = t("Máy chưa trực tuyến. Trang sẽ tự kết nối khi máy sẵn sàng…");
          notice.hidden = false;
          await new Promise(resolve => setTimeout(resolve, 3_000));
        }
      }
      history.replaceState(null, "", location.pathname);
      return;
    } catch (error) {
      showJoinForm();
      joinError.textContent = error.message;
      return;
    }
  }
  showJoinForm();
}

function showJoinForm() {
  setStatus("waiting", t("Nhập mã truy cập để kết nối"));
  notice.textContent = t("Nhập mã để xem và điều khiển.");
  notice.hidden = false;
  openPrompt.hidden = true;
  join.hidden = false;
  try { joinCode.value = localStorage.getItem("ant-customer-key") ?? localStorage.getItem("ant-room-code") ?? ""; } catch { /* storage unavailable */ }
  if (joinCode.value) joinCode.select();
  joinCode.focus();
}

async function claimByCode(code) {
  const controller = controllerToken();
  const response = await fetch(`/api/rooms/${encodeURIComponent(code)}/claim`, {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ controller }), signal: aborter.signal,
  });
  if (response.status === 404) {
    const offline = new Error(t("Mã không đúng, hoặc máy chưa bật chế độ thường trực hay đang ngoại tuyến."));
    offline.offline = true;
    throw offline;
  }
  if (response.status === 429) throw new Error(t("Bạn đã nhập sai quá nhiều lần. Đợi ít phút rồi thử lại."));
  if (response.status === 409) throw new Error(t("Máy đang bận: key này đang được mở ở một phiên khác."));
  if (!response.ok) throw new Error(t("Không kết nối được tới máy chủ."));
  const session = await response.json();
  id = session.id;
  roomCode = code;
  activeController = controller;
  try { localStorage.setItem("ant-room-code", code); } catch { /* storage unavailable */ }
  join.hidden = true;
  disconnect.disabled = false;
  await enterSession(session, controller, true);
}

function deadKeyError(text) {
  const dead = new Error(text.includes("revoked")
    ? t("Key đã bị thu hồi. Liên hệ người bán để được hỗ trợ.")
    : t("Key đã hết hạn. Gia hạn key để chơi tiếp."));
  dead.keyDead = true;
  return dead;
}

async function claimByKey(keyValue, regionId = 0, opts = {}) {
  const controller = controllerToken();
  const payload = { controller };
  if (regionId) payload.region = regionId;
  if (opts.host) payload.host = opts.host;
  if (opts.assignNew) payload.assignNew = true;
  const response = await fetch(`/api/keys/${encodeURIComponent(keyValue)}/claim`, {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify(payload), signal: aborter.signal,
  });
  if (response.status === 404) {
    const offline = new Error(t("Máy của key này đang ngoại tuyến. Đợi máy mở chia sẻ rồi thử lại."));
    offline.offline = true;
    // A floating key's claim names the machine it was assigned, so
    // the page can offer to remote-open exactly that one.
    try {
      const data = await response.clone().json();
      if (data.assignedRegion) offline.assignedRegion = data.assignedRegion;
      if (data.assignedHost) offline.assignedHost = data.assignedHost;
    } catch { /* plain-text 404 from a bound key */ }
    throw offline;
  }
  if (response.status === 403) {
    throw deadKeyError(await response.text());
  }
  if (response.status === 429) throw new Error(t("Bạn đã thử quá nhiều lần. Đợi ít phút rồi thử lại."));
  if (response.status === 409) {
    const text = await response.text();
    if (text.includes("no free machine")) {
      const none = new Error(t("Tất cả máy đang bận. Thử lại sau ít phút."));
      none.noMachine = true;
      throw none;
    }
    if (text.includes("slots full")) {
      const full = new Error(t("Key đã dùng đủ số máy cho phép."));
      full.slotsFull = true;
      throw full;
    }
    const conflict = new Error(t("Máy đang bận: key này đang được mở ở một phiên khác."));
    conflict.conflict = true;
    throw conflict;
  }
  if (!response.ok) throw new Error(t("Không kết nối được tới máy chủ."));
  const session = await response.json();
  id = session.id;
  customerKey = keyValue;
  keyRegion = session.region ?? regionId;
  keyHost = session.host ?? "";
  keyExpiresAt = session.keyExpiresAt ?? 0;
  activeController = controller;
  try { localStorage.setItem("ant-customer-key", keyValue); } catch { /* storage unavailable */ }
  join.hidden = true;
  openPrompt.hidden = true;
  disconnect.disabled = false;
  await enterSession(session, controller, true);
  startKeyCountdown();
}

// claimWatch registers a view-only watcher on a region's live session:
// the page receives snapshots of the machine's screen without taking its
// controller slot, so it can peek while someone else plays.
async function claimWatch(keyValue, regionId = 0, hostId = "") {
  const body = { region: regionId };
  if (hostId) body.host = hostId;
  const response = await fetch(`/api/keys/${encodeURIComponent(keyValue)}/watch`, {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body), signal: aborter.signal,
  });
  if (response.status === 404) {
    const offline = new Error(t("Máy đang ngoại tuyến nên chưa xem được."));
    offline.offline = true;
    throw offline;
  }
  if (response.status === 403) {
    throw deadKeyError(await response.text());
  }
  if (response.status === 429) throw new Error(t("Bạn đã thử quá nhiều lần. Đợi ít phút rồi thử lại."));
  if (!response.ok) throw new Error(t("Không kết nối được tới máy chủ."));
  return response.json();
}

// createWatchView polls a watched session's preview snapshots into an
// img element. When the session rotates (the phone restarts sharing) it
// re-claims the watch against the region's current session a few times
// before giving up. stop() releases the watch on the server.
function createWatchView(keyValue, regionId, img, onMessage, hostId = "") {
  let stopped = false, timer = 0, sessionId = "", token = "", url = "", failures = 0;
  async function tick() {
    if (stopped) return;
    try {
      if (!token) {
        const data = await claimWatch(keyValue, regionId, hostId);
        sessionId = data.id;
        token = data.watchToken;
      }
      const response = await fetch(`/api/sessions/${sessionId}/preview.jpg`, {
        headers: { Authorization: `Bearer ${token}` },
      });
      if (response.status === 404) {
        token = "";
        sessionId = "";
        if (++failures > 5) {
          onMessage(t("Máy đã ngắt chia sẻ nên phiên xem kết thúc."));
          stop();
          return;
        }
      } else if (response.ok) {
        failures = 0;
        const blob = await response.blob();
        const next = URL.createObjectURL(blob);
        img.src = next;
        img.hidden = false;
        if (url) URL.revokeObjectURL(url);
        url = next;
      }
      // 204: the phone has not published a snapshot yet — keep waiting.
    } catch (error) {
      if (error.keyDead) {
        onMessage(error.message);
        stop();
        return;
      }
      // Transient failures retry on the next tick.
    }
    if (!stopped) timer = setTimeout(tick, 2_500);
  }
  function stop() {
    if (stopped) return;
    stopped = true;
    clearTimeout(timer);
    if (url) URL.revokeObjectURL(url);
    if (sessionId && token) {
      fetch(`/api/sessions/${sessionId}/watch`, {
        method: "DELETE", headers: { Authorization: `Bearer ${token}` }, keepalive: true,
      }).catch(() => {});
    }
  }
  tick();
  return { stop };
}

// fetchKeyInfo lists the regions a key rents (with live flags) without
// claiming any of them; the hub uses it to lay out the buyer's machines.
async function fetchKeyInfo(keyValue) {
  const response = await fetch(`/api/keys/${encodeURIComponent(keyValue)}/info`, {
    method: "POST", signal: aborter.signal,
  });
  if (response.status === 404) throw new Error(t("Key không đúng."));
  if (response.status === 403) throw deadKeyError(await response.text());
  if (response.status === 429) throw new Error(t("Bạn đã thử quá nhiều lần. Đợi ít phút rồi thử lại."));
  if (!response.ok) throw new Error(t("Không kết nối được tới máy chủ."));
  return response.json();
}

// enterWithKey is the buyer entry for a typed or linked key: a key renting
// several machines opens the hub; a single-machine key claims it directly —
// or, when that machine is off but the phone is listening, offers the
// remote-open button instead of failing.
async function enterWithKey(keyValue) {
  const info = await fetchKeyInfo(keyValue);
  if (info.floating) {
    await enterFloatingKey(keyValue, info);
    return;
  }
  if (info.regions.length > 1) {
    enterHub(keyValue, info);
    return;
  }
  const only = info.regions[0];
  if (only && !only.live && (only.hostOnline ?? info.hostOnline)) {
    showOpenPrompt(keyValue, only);
    return;
  }
  // A standing region cycles through short offline gaps (session
  // rotation, the post-viewer drain, the phone's retry backoff); a
  // buyer who just opened the link waits through them like the join
  // form does instead of bouncing off a single miss.
  const waitDeadline = Date.now() + 90_000;
  for (;;) {
    try {
      await claimByKey(keyValue, only?.region ?? 0, { host: only?.host ?? "" });
      return;
    } catch (error) {
      // Someone else is playing this machine: offer the view-only peek
      // instead of a dead end.
      if (error.conflict && only) {
        showWatchPrompt(keyValue, only);
        return;
      }
      if (!error.offline || Date.now() >= waitDeadline) throw error;
      setStatus("waiting", t("Đang chờ máy trực tuyến…"));
      await new Promise(resolve => setTimeout(resolve, 3_000));
    }
  }
}

// enterFloatingKey is the buyer entry for a machine-less key: the
// key rents a number of machines, not specific ones. With several
// slots (or machines already held) the hub shows what it holds plus
// a "find a free machine" action; with one slot the claim goes
// straight through and the server assigns a free machine.
async function enterFloatingKey(keyValue, info) {
  const held = info.regions ?? [];
  if ((info.slots ?? 1) > 1 || held.length > 1) {
    enterHub(keyValue, info);
    return;
  }
  if (held.length === 1) {
    const only = held[0];
    if (!only.live && (only.hostOnline ?? info.hostOnline)) {
      showOpenPrompt(keyValue, only);
      return;
    }
    await claimFloatingLoop(keyValue, only.region, only);
    return;
  }
  if (!info.hostOnline && !info.freeAvailable) {
    throw new Error(t("Điện thoại đang ngoại tuyến. Thử lại sau ít phút."));
  }
  await claimFloatingLoop(keyValue, 0, null);
}

// claimFloatingLoop claims one machine for a floating key, waiting
// through offline gaps like the single-machine path. When the
// server assigned a machine that is still off, it hands over to
// the remote-open prompt for exactly that machine.
async function claimFloatingLoop(keyValue, regionId, entry) {
  const waitDeadline = Date.now() + 90_000;
  for (;;) {
    try {
      await claimByKey(keyValue, regionId, { host: entry?.host ?? "" });
      return;
    } catch (error) {
      if (error.assignedRegion) {
        const fresh = await fetchKeyInfo(keyValue);
        const assigned = (fresh.regions ?? []).find(item =>
          item.region === error.assignedRegion
          && (item.host || "main") === (error.assignedHost || "main"));
        if (assigned) {
          showOpenPrompt(keyValue, assigned);
          return;
        }
        throw error;
      }
      if (error.noMachine || error.slotsFull || error.keyDead) throw error;
      if (error.conflict && entry) {
        showWatchPrompt(keyValue, entry);
        return;
      }
      if (!error.offline || Date.now() >= waitDeadline) throw error;
      setStatus("waiting", t("Đang chờ máy trực tuyến…"));
      await new Promise(resolve => setTimeout(resolve, 3_000));
    }
  }
}

let pendingWatch = null;
let singleWatch = null;

function showWatchPrompt(keyValue, entry) {
  pendingWatch = { key: keyValue, region: entry.region, host: entry.host ?? "", label: regionLabel(entry) };
  pendingOpen = null;
  try { localStorage.setItem("ant-customer-key", keyValue); } catch { /* storage unavailable */ }
  join.hidden = true;
  openText.textContent = t("{0} đang bận vì key đang được mở ở một phiên khác. Bạn có thể xem trực tiếp (chỉ xem) trong lúc chờ phiên đó đóng.", regionLabel(entry));
  openError.textContent = "";
  openButton.disabled = false;
  openButton.textContent = t("Xem máy (chỉ xem)");
  openPrompt.hidden = false;
  setStatus("waiting", t("Máy đang bận"));
  notice.hidden = true;
}

function startSingleWatch() {
  const { key: keyValue, region: regionId, host: hostId, label } = pendingWatch;
  pendingWatch = null;
  openPrompt.hidden = true;
  workspaceEl.hidden = false;
  machinesEl.hidden = true;
  video.hidden = true;
  frameImage.hidden = true;
  notice.textContent = t("Đang chờ hình xem trước từ máy…");
  notice.hidden = false;
  back.disabled = true;
  disconnect.disabled = false;
  setStatus("connected", t("Đang xem {0} (chỉ xem)", label));
  singleWatch = createWatchView(keyValue, regionId, frameImage, message => {
    stopSingleWatch(message);
  }, hostId);
  frameImage.addEventListener("load", function onLoad() {
    notice.hidden = true;
    frameImage.removeEventListener("load", onLoad);
  });
}

function stopSingleWatch(message) {
  singleWatch?.stop();
  singleWatch = null;
  frameImage.removeAttribute("src");
  frameImage.hidden = true;
  video.hidden = false;
  workspaceEl.hidden = true;
  disconnect.disabled = true;
  showJoinForm();
  if (message) joinError.textContent = message;
}

// machineKeyOf is a machine's page-side identity: region numbers repeat
// across host devices, so hub tiles, tabs and focus track the composite.
function machineKeyOf(entry) {
  return `${entry.host || "main"}:${entry.region}`;
}

// regionLabel is how a machine is named for buyers: its in-app name when
// the phone reported one, with the region number kept for reference —
// plus the host device when it is not the main one, so two "Máy 1"s on
// different phones stay tellable apart.
function regionLabel(entry) {
  const base = entry.name ? t("{0} · Máy {1}", entry.name, entry.region) : t("Máy {0}", entry.region);
  return entry.host && entry.host !== "main" ? `${base} · ${entry.host}` : base;
}

// requestOpen asks the machine's own phone (through the relay) to open
// a region of this key. Resolves with the HTTP status; throws only on
// network failure.
async function requestOpen(keyValue, regionId, hostId = "") {
  const body = { region: regionId };
  if (hostId) body.host = hostId;
  const response = await fetch(`/api/keys/${encodeURIComponent(keyValue)}/open`, {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body), signal: aborter.signal,
  });
  if (response.status === 403) {
    throw deadKeyError(await response.text());
  }
  return response.status;
}

// claimKeyWithWait claims a region that is on its way up (remote-opened):
// the phone needs time to launch the region and start sharing, so offline
// answers are retried for up to two minutes.
async function claimKeyWithWait(keyValue, regionId, hostId = "") {
  const deadline = Date.now() + 120_000;
  for (;;) {
    try {
      await claimByKey(keyValue, regionId, { host: hostId });
      return;
    } catch (error) {
      if (!error.offline || Date.now() >= deadline) throw error;
      setStatus("waiting", t("Đang chờ máy mở và bắt đầu chia sẻ…"));
      await new Promise(resolve => setTimeout(resolve, 3_000));
    }
  }
}

let pendingOpen = null;

function showOpenPrompt(keyValue, entry) {
  pendingOpen = { key: keyValue, region: entry.region, entry };
  pendingWatch = null;
  try { localStorage.setItem("ant-customer-key", keyValue); } catch { /* storage unavailable */ }
  join.hidden = true;
  openText.textContent = t("{0} của key này đang tắt. Bấm \"Mở máy\" để mở máy ngay trên điện thoại — máy chia sẻ xong trang sẽ tự kết nối.", regionLabel(entry));
  openError.textContent = "";
  openButton.disabled = false;
  openButton.textContent = t("Mở máy");
  openPrompt.hidden = false;
  setStatus("waiting", t("Máy đang tắt"));
  notice.hidden = true;
}

openButton.addEventListener("click", async () => {
  if (pendingWatch) {
    startSingleWatch();
    return;
  }
  if (!pendingOpen) return;
  const pending = pendingOpen;
  const { key: keyValue, region: regionId } = pending;
  const hostId = pending.entry?.host ?? "";
  openButton.disabled = true;
  openButton.textContent = t("Đang mở máy…");
  openError.textContent = "";
  try {
    const openStatus = await requestOpen(keyValue, regionId, hostId);
    if (openStatus === 503) {
      openError.textContent = t("Điện thoại vừa mất kết nối tới máy chủ. Thử lại sau ít phút.");
      openButton.disabled = false;
      openButton.textContent = t("Mở máy");
      return;
    }
    if (openStatus !== 200 && openStatus !== 202) throw new Error(t("Không gửi được lệnh mở máy."));
    openPrompt.hidden = true;
    pendingOpen = null;
    await claimKeyWithWait(keyValue, regionId, hostId);
  } catch (error) {
    if (error.keyDead) {
      openPrompt.hidden = true;
      pendingOpen = null;
      showJoinForm();
      joinError.textContent = error.message;
      return;
    }
    // The wait failed AFTER the prompt was hidden (the machine opened
    // but never started sharing, etc.): bring the prompt back, or the
    // error lands in a hidden element and the buyer is stuck on a dead
    // page with no way forward but a reload.
    showOpenPrompt(pending.key, pending.entry);
    openError.textContent = error.message || t("Không mở được máy.");
  }
});

// claimEmbeddedKey is a hub tile's claim: wait through the region's offline
// gaps (up to 90 s) and through a controller-slot handover (up to 20 s).
async function claimEmbeddedKey(keyValue) {
  const target = Number(region) || 0;
  const offlineDeadline = Date.now() + 90_000;
  const conflictDeadline = Date.now() + 20_000;
  for (;;) {
    try {
      await claimByKey(keyValue, target, { assignNew: assign === "1", host: host ?? "" });
      return;
    } catch (error) {
      if (error.keyDead) throw error;
      if (error.offline && Date.now() < offlineDeadline) {
        setStatus("waiting", t("Đang chờ máy trực tuyến…"));
        await new Promise(resolve => setTimeout(resolve, 3_000));
        continue;
      }
      if (error.conflict && Date.now() < conflictDeadline) {
        await new Promise(resolve => setTimeout(resolve, 1_500));
        continue;
      }
      throw error;
    }
  }
}

function formatRemaining(ms) {
  const minutes = Math.floor(ms / 60_000);
  if (minutes >= 60 * 24) return `${fmtUnit(Math.floor(minutes / (60 * 24)), "ngày", "day")} ${fmtUnit(Math.floor((minutes % (60 * 24)) / 60), "giờ", "hour")}`;
  if (minutes >= 60) return `${fmtUnit(Math.floor(minutes / 60), "giờ", "hour")} ${fmtUnit(minutes % 60, "phút", "minute")}`;
  return fmtUnit(Math.max(1, minutes), "phút", "minute");
}

function startKeyCountdown() {
  clearInterval(keyTimer);
  clearTimeout(keyEndTimer);
  if (!keyExpiresAt) {
    keyTime.hidden = true;
    keyRenew.hidden = true;
    return;
  }
  const deadline = keyExpiresAt;
  const update = () => {
    const left = deadline - Date.now();
    if (left <= 0) return;
    keyTime.hidden = false;
    keyTime.dataset.warn = String(left < 10 * 60_000);
    keyTime.textContent = t("Key còn hiệu lực: {0}", formatRemaining(left));
    // A day ahead is early enough to top up calmly; the old
    // 10-minute warning fired while the player was mid-game.
    if (customerKey && left < 24 * 3600_000) {
      keyRenewLink.href = `/status#renew=${encodeURIComponent(customerKey)}`;
      keyRenew.hidden = false;
    } else {
      keyRenew.hidden = true;
    }
  };
  update();
  keyTimer = setInterval(update, 15_000);
  const endMessage = t("Key đã hết hạn. Gia hạn key để chơi tiếp.");
  const onDeadline = async () => {
    if (hub) {
      exitHub(endMessage);
    } else if (!ended) {
      end(endMessage);
    }
  };
  // A setTimeout delay is a signed 32-bit millisecond count: anything
  // past ~24.8 days overflows and fires at once, which used to end
  // month-long keys the moment they connected. Arm in slices of at
  // most an hour and re-check the deadline on each wake.
  const armEndTimer = () => {
    const left = deadline - Date.now();
    if (left <= 0) {
      onDeadline();
      return;
    }
    keyEndTimer = setTimeout(armEndTimer, Math.min(left, 3_600_000));
  };
  armEndTimer();
}

joinForm.addEventListener("submit", async event => {
  event.preventDefault();
  // Copying a credential out of a console window can smuggle in spaces and
  // line breaks; neither keys nor codes contain whitespace. A bought key is
  // 12 characters from a confusion-free alphabet (typed with or without its
  // display dashes); a region code is a long token.
  const raw = joinCode.value.replace(/\s+/g, "");
  const keyCandidate = raw.toUpperCase().replace(/-/g, "");
  const isKey = /^[A-HJ-KM-NP-Z2-9]{12}$/.test(keyCandidate);
  if (!isKey && !/^[\w-]{16,64}$/.test(raw)) {
    joinError.textContent = t("Key gồm 12 ký tự (dạng XXXX-XXXX-XXXX); mã máy gồm 16–64 ký tự chữ, số, dấu - hoặc _.");
    return;
  }
  const claim = isKey ? () => enterWithKey(keyCandidate) : () => claimByCode(raw);
  joinError.textContent = "";
  joinSubmit.disabled = true;
  markEstablished();
  setStatus("waiting", t("Đang tìm máy…"));
  try {
    // A standing region cycles through short offline gaps between attempts;
    // wait through them instead of bouncing the viewer off a single miss.
    const waitDeadline = Date.now() + 90_000;
    for (;;) {
      try {
        await claim();
        break;
      } catch (error) {
        if (!error.offline || ended || Date.now() >= waitDeadline) throw error;
        setStatus("waiting", t("Đang chờ máy trực tuyến…"));
        await new Promise(resolve => setTimeout(resolve, 3_000));
        if (ended) return;
      }
    }
  } catch (error) {
    if (ended) return;
    if (roomCode || customerKey) {
      end(error.message || t("Không kết nối được phiên điều khiển."));
      return;
    }
    joinError.textContent = error.message || t("Không kết nối được.");
    setStatus("waiting", t("Nhập mã truy cập để kết nối"));
  } finally {
    joinSubmit.disabled = false;
  }
});

// Prefer H.264 in the answer: phones decode it in hardware, which
// keeps the picture smooth without cooking the viewer's CPU. The
// full codec list is kept (only reordered), so a host that cannot
// encode H.264 still negotiates its usual VP8/VP9.
function preferHardwareVideoCodecs(pc) {
  try {
    const caps = RTCRtpReceiver.getCapabilities?.("video");
    if (!caps?.codecs?.length) return;
    const rank = (codec) => {
      const mime = codec.mimeType.toLowerCase();
      return mime === "video/h264" ? 0 : mime === "video/vp8" ? 1 : 2;
    };
    const sorted = [...caps.codecs].sort((a, b) => rank(a) - rank(b));
    for (const transceiver of pc.getTransceivers()) {
      if (transceiver.receiver?.track?.kind === "video" && transceiver.setCodecPreferences) {
        transceiver.setCodecPreferences(sorted);
      }
    }
  } catch { /* codec preferences are an optimisation, never a blocker */ }
}

// --- Connection quality overlay -------------------------------------
// Polls the WebRTC stats every 2 s while a peer is live: inbound
// video FPS, receive bitrate (from the byte counter's slope) and
// the candidate pair's round-trip time. A buyer reporting "lag"
// can read these numbers to the shop instead of guessing.
const netstats = document.getElementById("netstats");
let netstatsTimer = 0;
let netstatsLast = null;
function startNetStats() {
  if (netstatsTimer) return;
  netstatsLast = null;
  netstatsTimer = setInterval(async () => {
    if (ended || !peer) {
      clearInterval(netstatsTimer);
      netstatsTimer = 0;
      netstats.hidden = true;
      return;
    }
    if (peer.connectionState !== "connected") return;
    try {
      const report = await peer.getStats();
      let fps = 0, bytes = 0, rtt = 0;
      report.forEach((entry) => {
        if (entry.type === "inbound-rtp" && entry.kind === "video") {
          fps = entry.framesPerSecond ?? 0;
          bytes = entry.bytesReceived ?? 0;
        }
        if (entry.type === "candidate-pair" && entry.state === "succeeded") {
          rtt = entry.currentRoundTripTime ?? 0;
        }
      });
      const now = performance.now();
      let mbps = 0;
      if (netstatsLast && now > netstatsLast.at) {
        mbps = (bytes - netstatsLast.bytes) * 8 / ((now - netstatsLast.at) / 1000) / 1e6;
      }
      netstatsLast = { bytes, at: now };
      netstats.textContent = `${Math.round(fps)} FPS · ${mbps.toFixed(1)} Mbps · ${Math.round(rtt * 1000)} ms`;
      netstats.hidden = false;
    } catch { /* stats are best-effort */ }
  }, 2000);
}

async function enterSession(session, controller, standing) {
  activeController = controller;
  notice.textContent = t("Đang chờ hình ảnh từ Ant Container…");
  if (session.xepGach && !ended) watchXepGach();
  if (session.autoMate && !ended) watchAutoMate();
  // Standing rooms are renewed by the app, so the first expiry does not apply;
  // the session ends when the phone stops sharing or the connection drops.
  if (!standing) {
    expiryTimer = setTimeout(() => end(t("Phiên điều khiển đã hết hạn.")),
      Math.max(0, Math.min(900_000, session.expiresAt - Date.now())));
  }
  if (session.transport === "https") {
    if (session.webSocket && await startHttpsSocket(controller)) {
      markEstablished(); // Established: the socket is streaming.
      return;
    }
    if (!ended) await useHttpsRelay(controller);
    return;
  }
  setStatus("waiting", t("Đang ghép nối với Ant Container"));
  let offer;
  while (!offer && !ended) offer = await signal("offer", controller);
  if (ended) return;

  peer = new RTCPeerConnection({ iceServers: session.iceServers });
  startNetStats();
  peer.addEventListener("track", ({ track, streams, receiver }) => {
    if (!ended && track.kind === "video") {
      // A small fixed jitter target keeps frames arriving evenly on
      // variable phone networks instead of bunching up after every
      // stall — smoother motion for ~150 ms of extra latency.
      try {
        if ("jitterBufferTarget" in receiver) receiver.jitterBufferTarget = 150;
        if ("playoutDelayHint" in receiver) receiver.playoutDelayHint = 0.15;
      } catch { /* older browsers: default buffering */ }
      video.srcObject = streams[0] ?? new MediaStream([track]);
      video.play().catch(() => setStatus("waiting", t("Chạm vào video để bắt đầu xem")));
    }
  });
  peer.addEventListener("datachannel", ({ channel }) => {
    if (ended) { channel.close(); return; }
    if (channel.label === "moves") { moves = channel; return; }
    if (channel.label !== "control" || control) { channel.close(); return; }
    control = channel;
    control.addEventListener("open", refreshControls);
    control.addEventListener("close", () => end(t("Kênh điều khiển đã đóng. (ice={0}, peer={1})", peer.iceConnectionState, peer.connectionState)));
    refreshControls();
  });
  peer.addEventListener("connectionstatechange", () => {
    clearTimeout(disconnectTimer);
    const state = peer.connectionState;
    if (state === "failed" || state === "closed") {
      end(t("Mất kết nối với màn ảo. (ice={0}) Kiểm tra TURN nếu VMOS và trình duyệt ở khác mạng.", peer.iceConnectionState));
    } else if (state === "disconnected") {
      cancelPointer();
      refreshControls();
      setStatus("waiting", t("Đang nối lại"));
      disconnectTimer = setTimeout(() => end(t("Không nối lại được phiên điều khiển.")), 15_000);
    } else {
      refreshControls();
    }
  });
  await peer.setRemoteDescription(offer);
  preferHardwareVideoCodecs(peer);
  await peer.setLocalDescription(await peer.createAnswer());
  await waitForGathering(peer);
  await signal("answer", controller, peer.localDescription.toJSON());
  // Established: the handshake completed. Resetting the give-up state
  // HERE (not at claim time) is what lets end() actually give up when
  // claim succeeds but session setup keeps failing (e.g. the offer
  // 404s because the phone rotated the session in between).
  markEstablished();
}

const commands = { down: 0, move: 1, up: 2, cancel: 3, back: 4, quality: 5 };

// The hub steers tile quality with postMessage: the tile being controlled
// streams full scale, background grid tiles ask the phone for the small
// step. The hint rides the control channel as action 5 with the scale in x.
let pendingQuality;
function sendQuality() {
  if (pendingQuality === undefined || control?.readyState !== "open") return;
  const packet = new DataView(new ArrayBuffer(9));
  packet.setUint8(0, commands.quality);
  packet.setFloat32(1, pendingQuality);
  packet.setFloat32(5, 0);
  try { control.send(packet.buffer); } catch { /* channel closing */ }
}

if (embedded) {
  window.addEventListener("message", event => {
    if (event.origin === location.origin && typeof event.data?.antQuality === "number") {
      pendingQuality = event.data.antQuality;
      sendQuality();
    }
  });
  display.addEventListener("pointerdown", () => {
    window.parent?.postMessage({ antFocus: true }, location.origin);
  }, true);
}

function send(type, x = 0, y = 0) {
  if (ended) return false;
  const packet = new DataView(new ArrayBuffer(9));
  packet.setUint8(0, commands[type]);
  packet.setFloat32(1, x);
  packet.setFloat32(5, y);
  // Moves prefer the unreliable side channel when the app offers one: a lost move is
  // worthless once a newer position exists, so it must never wait for retransmission.
  if (type === "move" && moves?.readyState === "open" && moves.bufferedAmount <= 16_384) {
    try { moves.send(packet.buffer); return true; } catch { /* fall back to control */ }
  }
  if (control?.readyState !== "open" || control.bufferedAmount > 16_384) return false;
  try { control.send(packet.buffer); return true; } catch { return false; }
}

function pointerPosition(event, clamp) {
  const imageWidth = usingHTTPS ? frameWidth : video.videoWidth;
  const imageHeight = usingHTTPS ? frameHeight : video.videoHeight;
  if (!imageWidth || !imageHeight) return null;
  const rect = display.getBoundingClientRect();
  const scale = Math.min(rect.width / imageWidth, rect.height / imageHeight);
  const width = scale * imageWidth, height = scale * imageHeight;
  if (!width || !height) return null;
  const x = (event.clientX - rect.left - (rect.width - width) / 2) / width;
  const y = (event.clientY - rect.top - (rect.height - height) / 2) / height;
  if (!clamp && (x < 0 || x > 1 || y < 0 || y > 1)) return null;
  return [Math.max(0, Math.min(1, x)), Math.max(0, Math.min(1, y))];
}

function flushMove() {
  if (moveFrame !== undefined) cancelAnimationFrame(moveFrame);
  moveFrame = undefined;
  if (pointer && latestMove) {
    send("move", ...latestMove);
    pointer.position = latestMove;
  }
  latestMove = undefined;
}

function finishPointer(type, position) {
  if (!pointer) return;
  flushMove();
  const { id: pointerId, position: last } = pointer;
  pointer = undefined;
  if (!send(type, ...(position ?? last)) && !ended && control?.readyState === "open") {
    control.close();
  }
  if (display.hasPointerCapture(pointerId)) display.releasePointerCapture(pointerId);
}

function cancelPointer() { finishPointer("cancel"); }

video.addEventListener("loadeddata", refreshControls);
display.addEventListener("pointerdown", event => {
  if (event.button !== 0 || pointer || display.dataset.controlling !== "true") return;
  const position = pointerPosition(event, false);
  if (!position || !send("down", ...position)) return;
  event.preventDefault();
  pointer = { id: event.pointerId, position };
  display.setPointerCapture(event.pointerId);
});
display.addEventListener("pointermove", event => {
  if (pointer?.id !== event.pointerId) return;
  latestMove = pointerPosition(event, true);
  if (moveFrame === undefined) moveFrame = requestAnimationFrame(flushMove);
});
display.addEventListener("pointerup", event => {
  if (pointer?.id === event.pointerId) finishPointer("up", pointerPosition(event, true));
});
for (const name of ["pointercancel", "lostpointercapture"]) {
  display.addEventListener(name, event => { if (pointer?.id === event.pointerId) cancelPointer(); });
}
display.addEventListener("contextmenu", event => event.preventDefault());
video.addEventListener("click", () => { if (video.paused && video.srcObject) video.play().catch(() => {}); });
window.addEventListener("blur", cancelPointer);
window.addEventListener("pagehide", () => { userEnded = true; end(t("Phiên đã đóng.")); });
window.addEventListener("hashchange", () => {
  if (new URLSearchParams(location.hash.slice(1)).has("key")) location.reload();
});

// --- Seamless keyboard ------------------------------------------------
// No visible field and no button: an invisible catcher input holds
// focus while controlling, and whatever lands in it streams to the
// phone as text deltas (action 6: delete N chars, insert text) plus
// single Android key codes (action 7). The page forwards COMPOSED
// text — after the buyer's own IME — so Vietnamese typed through
// Unikey or Gboard arrives finished and correctly accented. On a
// computer the catcher takes focus on the first click into the
// picture (and the first keystroke, if it starts unfocused); on a
// phone, a half-second press on the picture raises the keyboard.
const kbCatcher = document.getElementById("kb-catcher");
const KB_KEYS = { Tab: 61, Escape: 111, ArrowLeft: 21, ArrowRight: 22, ArrowUp: 19, ArrowDown: 20 };
const KB_ENTER = 66;
let kbSent = "";
let kbComposing = false;
let kbWanted = false;
let kbPress = null;

function kbSendable() {
  return !ended && control?.readyState === "open" && control.bufferedAmount <= 16_384;
}

function sendTextPacket(deleteBefore, insert, enter) {
  const text = new TextEncoder().encode(insert);
  const packet = new DataView(new ArrayBuffer(9 + text.length));
  packet.setUint8(0, 6);
  packet.setUint8(1, enter ? 1 : 0);
  packet.setUint16(2, deleteBefore);
  packet.setUint16(4, text.length);
  new Uint8Array(packet.buffer, 9).set(text);
  if (!kbSendable()) return false;
  try { control.send(packet.buffer); return true; } catch { return false; }
}

// One delta may need several packets: each carries at most 240
// UTF-8 bytes, split on character boundaries. Reports whether
// every packet was accepted by the channel.
function sendTextDelta(deleteBefore, insert, enter = false) {
  const encoder = new TextEncoder();
  let rest = insert;
  let del = deleteBefore;
  for (;;) {
    let chunk = "", bytes = 0;
    for (const ch of rest) {
      const size = encoder.encode(ch).length;
      if (bytes + size > 240) break;
      chunk += ch;
      bytes += size;
    }
    rest = rest.slice(chunk.length);
    const last = rest === "";
    if (!sendTextPacket(del, chunk, last && enter)) return false;
    del = 0;
    if (last) return true;
  }
}

function sendKeyCode(code) {
  const packet = new DataView(new ArrayBuffer(9));
  packet.setUint8(0, 7);
  packet.setInt32(1, code);
  if (!kbSendable()) return;
  try { control.send(packet.buffer); } catch { /* channel closing */ }
}

// The catcher mirrors what this page believes the game field
// holds; every edit becomes a suffix delta (delete the changed
// tail, insert the new one), which stays correct for appends,
// backspaces and mid-text fixes alike. The mirror advances chunk
// by chunk over what the channel actually accepted — a packet
// dropped to a full buffer leaves the mirror behind, so the next
// sync re-derives the unsent remainder instead of desyncing the
// game field for the rest of the session.
function kbSync() {
  if (kbComposing) return;
  const value = kbCatcher.value;
  if (value === kbSent) return;
  let prefix = 0;
  while (prefix < value.length && prefix < kbSent.length && value[prefix] === kbSent[prefix]) prefix++;
  let deleteBefore = kbSent.length - prefix;
  let insert = value.slice(prefix);
  const encoder = new TextEncoder();
  while (deleteBefore > 0 || insert) {
    let chunk = "", bytes = 0;
    for (const ch of insert) {
      const size = encoder.encode(ch).length;
      if (bytes + size > 240) break;
      chunk += ch;
      bytes += size;
    }
    if (!sendTextPacket(deleteBefore, chunk, false)) return;
    kbSent = kbSent.slice(0, kbSent.length - deleteBefore) + chunk;
    deleteBefore = 0;
    insert = insert.slice(chunk.length);
  }
}

function focusCatcher() {
  if (document.activeElement !== kbCatcher) kbCatcher.focus({ preventScroll: true });
}

kbCatcher.addEventListener("input", kbSync);
kbCatcher.addEventListener("compositionstart", () => { kbComposing = true; });
kbCatcher.addEventListener("compositionend", () => { kbComposing = false; kbSync(); });
kbCatcher.addEventListener("keydown", event => {
  if (event.isComposing || kbComposing) return; // The IME owns these keys.
  if (event.key === "Enter") {
    event.preventDefault();
    sendKeyCode(KB_ENTER);
    kbCatcher.value = "";
    kbSent = "";
  } else if (event.key === "Backspace" && kbCatcher.value === "") {
    // Nothing left in the mirror: the press still belongs to the
    // game field, which may hold text from before this page.
    event.preventDefault();
    sendTextDelta(1, "");
  } else if (KB_KEYS[event.key] !== undefined) {
    event.preventDefault();
    sendKeyCode(KB_KEYS[event.key]);
  }
});
kbCatcher.addEventListener("blur", () => {
  kbWanted = false;
  kbCatcher.value = "";
  kbSent = "";
});

// Typing that starts before the catcher ever took focus (a
// computer keyboard, right after connecting): hand the first
// keystroke straight over and take focus for the rest.
window.addEventListener("keydown", event => {
  if (ended || display.dataset.controlling !== "true") return;
  if (document.activeElement === kbCatcher) return;
  const active = document.activeElement;
  if (active && (active.tagName === "INPUT" || active.tagName === "TEXTAREA" || active.isContentEditable)) return;
  if (event.metaKey || event.ctrlKey || event.altKey || event.isComposing) return;
  if (event.key.length === 1) {
    event.preventDefault();
    // Seed the catcher with the keystroke too, so its mirror of
    // the game field stays truthful for later edits.
    if (sendTextDelta(0, event.key)) {
      kbCatcher.value += event.key;
      kbSent = kbCatcher.value;
    }
    focusCatcher();
  } else if (event.key === "Backspace") {
    event.preventDefault();
    if (sendTextDelta(1, "") && kbSent) {
      kbCatcher.value = kbCatcher.value.slice(0, -1);
      kbSent = kbCatcher.value;
    }
    focusCatcher();
  } else if (event.key === "Enter") {
    event.preventDefault();
    sendKeyCode(KB_ENTER);
    focusCatcher();
  }
});

display.addEventListener("pointerdown", event => {
  if (display.dataset.controlling !== "true") return;
  kbPress = { id: event.pointerId, at: performance.now(), x: event.clientX, y: event.clientY };
  if (event.pointerType === "mouse" || kbWanted) focusCatcher();
});
display.addEventListener("pointerup", event => {
  // A half-second, near-still press on a touch screen asks for the
  // keyboard. The focus call stays inside this gesture handler,
  // which is what mobile browsers require to raise it.
  if (kbPress?.id !== event.pointerId) return;
  const held = performance.now() - kbPress.at;
  const moved = Math.hypot(event.clientX - kbPress.x, event.clientY - kbPress.y);
  kbPress = null;
  if (held >= 550 && moved < 24 && event.pointerType !== "mouse"
      && display.dataset.controlling === "true") {
    kbWanted = true;
    focusCatcher();
    navigator.vibrate?.(10);
  }
});
display.addEventListener("pointercancel", () => { kbPress = null; });

// --- Multi-machine hub -------------------------------------------------
// The hub itself holds no session: each tile is this same page embedded
// with #embed=1, claiming one region of the key. List mode keeps a single
// tile (switching machines unloads the old tile, which frees its controller
// slot on pagehide); grid mode keeps every tile live at once, and each
// tile takes pointer input directly.

function enterHub(keyValue, info) {
  customerKey = keyValue;
  keyExpiresAt = info.keyExpiresAt ?? 0;
  try { localStorage.setItem("ant-customer-key", keyValue); } catch { /* storage unavailable */ }
  hub = {
    key: keyValue, mode: "list",
    active: info.regions[0] ? machineKeyOf(info.regions[0]) : "", regions: info.regions,
    focus: info.regions[0] ? machineKeyOf(info.regions[0]) : "",
    hostOnline: Boolean(info.hostOnline),
    floating: Boolean(info.floating),
    slots: info.slots ?? info.regions.length,
    freeAvailable: info.freeAvailable ?? 0,
    showAssign: false,
    assignTile: null,
    statusTimer: setInterval(refreshHubStatus, 15_000),
  };
  join.hidden = true;
  openPrompt.hidden = true;
  workspaceEl.hidden = true;
  machinesEl.hidden = false;
  if (hub.floating) {
    setStatus("connected", t("Key máy bất kỳ — đang giữ {0}/{1} máy", info.regions.length, hub.slots));
  } else {
    setStatus("connected", t("Key gồm {0} máy", info.regions.length));
  }
  startKeyCountdown();
  renderHubTabs();
  renderHubStage();
}

let hubRefreshInFlight = false;

async function refreshHubStatus() {
  if (!hub || hubRefreshInFlight) return;
  hubRefreshInFlight = true;
  try {
    const info = await fetchKeyInfo(hub.key);
    if (!hub) return;
    hub.regions = info.regions;
    if (info.slots != null) hub.slots = info.slots;
    if (info.freeAvailable != null) hub.freeAvailable = info.freeAvailable;
    hub.hostOnline = Boolean(info.hostOnline);
    if (info.keyExpiresAt && info.keyExpiresAt !== keyExpiresAt) {
      keyExpiresAt = info.keyExpiresAt;
      startKeyCountdown();
    }
    renderHubTabs();
    renderHubStage();
  } catch (error) {
    if (error.keyDead) exitHub(error.message);
    // Transient failures keep the last known state; tiles self-heal.
  } finally {
    hubRefreshInFlight = false;
  }
}

function renderHubTabs() {
  if (!hub) return;
  machineTabs.replaceChildren();
  for (const entry of hub.regions) {
    const tab = document.createElement("button");
    tab.type = "button";
    tab.className = "machine-tab";
    tab.dataset.active = String(hub.mode === "list" && machineKeyOf(entry) === hub.active);
    const dot = document.createElement("span");
    dot.className = "dot";
    dot.dataset.live = String(entry.live);
    dot.dataset.busy = String(entry.live && entry.busy);
    tab.append(dot, regionLabel(entry));
    tab.addEventListener("click", () => {
      hub.active = machineKeyOf(entry);
      hub.focus = machineKeyOf(entry);
      hub.showAssign = false;
      if (hub.mode !== "list") setHubMode("list");
      renderHubTabs();
      renderHubStage();
    });
    machineTabs.append(tab);
  }
  if (hub.floating && hub.regions.length < hub.slots) {
    const add = document.createElement("button");
    add.type = "button";
    add.className = "machine-tab";
    add.dataset.active = String(hub.showAssign && hub.mode === "list");
    add.textContent = t("➕ Tìm máy trống");
    add.addEventListener("click", () => {
      hub.showAssign = true;
      renderHubTabs();
      renderHubStage();
    });
    machineTabs.append(add);
  }
  modeListButton.dataset.active = String(hub.mode === "list");
  modeGridButton.dataset.active = String(hub.mode === "grid");
}

// A live tile whose page never reports a picture (the embedded page
// posts antReady once it is displaying) most likely never finished
// loading at all — the tunnel dropping the iframe's page load is the
// usual cause, and it otherwise leaves a dead white stage forever.
// The hub reloads such a tile, at most twice per tile.
function armTileWatchdog(tile) {
  let reloads = 0;
  const arm = () => {
    tile._watchdog = setTimeout(() => {
      if (tile._tileReady || !tile.isConnected || reloads >= 2) return;
      reloads++;
      tile.src = tile.src;
      arm();
    }, 25_000);
  };
  arm();
}

window.addEventListener("message", event => {
  if (event.origin !== location.origin) return;
  if (event.data?.antAssigned && hub && hub.assignTile && hub.assignTile.contentWindow === event.source) {
    // The assignment tile claimed its machine: adopt it in place as
    // that machine's tile so the stream is not claimed twice.
    const machineKey = event.data.antAssigned;
    hub.assignTile.dataset.region = machineKey;
    hub.assignTile.dataset.kind = "live";
    hub.assignTile = null;
    hub.active = machineKey;
    hub.focus = machineKey;
    refreshHubStatus();
    return;
  }
  if (!event.data?.antReady) return;
  for (const tile of stage.querySelectorAll("iframe")) {
    if (tile.contentWindow === event.source) {
      tile._tileReady = true;
      clearTimeout(tile._watchdog);
    }
  }
});

// hubTile builds one machine's stage element: a live embedded control page
// when the region is sharing, a "busy" placeholder when someone else holds
// it, or an offline placeholder with the remote open button when it is off.
function hubTile(entry) {
  if (entry.live && !entry.busy) {
    const tile = document.createElement("iframe");
    tile.src = `${location.pathname}#k=${encodeURIComponent(hub.key)}&region=${entry.region}&host=${encodeURIComponent(entry.host || "main")}&embed=1`;
    tile.title = regionLabel(entry);
    tile.allow = "autoplay; fullscreen";
    tile.allowFullscreen = true;
    tile.dataset.region = machineKeyOf(entry);
    tile.dataset.kind = "live";
    armTileWatchdog(tile);
    return tile;
  }
  const tile = document.createElement("div");
  tile.className = "open-tile";
  tile.dataset.region = machineKeyOf(entry);
  const label = document.createElement("p");
  tile.append(label);
  if (entry.live) { // live but held by another viewer
    tile.dataset.kind = "busy";
    label.textContent = t("{0} đang bận vì key đang được mở ở một phiên khác. Đóng phiên đó rồi quay lại.", regionLabel(entry));
    const watchButton = document.createElement("button");
    watchButton.type = "button";
    watchButton.textContent = t("Xem trực tiếp (chỉ xem)");
    watchButton.addEventListener("click", () => {
      tile.replaceWith(hubWatchTile(entry));
    });
    tile.append(watchButton);
    return tile;
  }
  tile.dataset.kind = "off";
  label.textContent = t("{0} đang tắt", regionLabel(entry));
  if (entry.hostOnline ?? hub.hostOnline) {
    const button = document.createElement("button");
    button.type = "button";
    button.textContent = t("Mở máy");
    button.addEventListener("click", async () => {
      button.disabled = true;
      button.textContent = t("Đang mở máy…");
      try {
        const openStatus = await requestOpen(hub.key, entry.region, entry.host ?? "");
        if (openStatus === 503) {
          label.textContent = t("Máy {0}: điện thoại vừa mất kết nối tới máy chủ.", entry.region);
          button.textContent = t("Mở máy");
          button.disabled = false;
          return;
        }
        if (openStatus !== 200 && openStatus !== 202) throw new Error("open failed");
        // Poll briskly so the tile flips to the live stream as soon as
        // the region has opened and started sharing.
        let bursts = 0;
        const burst = setInterval(() => {
          refreshHubStatus();
          if (++bursts >= 15 || !hub) clearInterval(burst);
        }, 3_000);
      } catch (error) {
        if (error.keyDead) {
          exitHub(error.message);
          return;
        }
        button.textContent = t("Mở máy");
        button.disabled = false;
      }
    });
    tile.append(button);
  } else {
    const note = document.createElement("p");
    note.textContent = t("Điện thoại chưa kết nối tới máy chủ nên chưa mở từ xa được.");
    tile.append(note);
  }
  return tile;
}

// hubWatchTile is the busy machine's peek view: preview snapshots in
// place of the control stream, with a way back to the busy placeholder.
function hubWatchTile(entry) {
  const tile = document.createElement("div");
  tile.className = "watch-tile";
  tile.dataset.region = machineKeyOf(entry);
  tile.dataset.kind = "watch";
  const img = document.createElement("img");
  img.alt = regionLabel(entry);
  img.hidden = true;
  const note = document.createElement("p");
  note.textContent = t("Đang xem {0} (chỉ xem) — đang chờ hình…", regionLabel(entry));
  const view = createWatchView(hub.key, entry.region, img, message => {
    note.textContent = message;
  }, entry.host ?? "");
  tile._watchView = view;
  img.addEventListener("load", () => {
    note.textContent = t("Đang xem {0} — chỉ xem, không điều khiển được.", regionLabel(entry));
  });
  const stopButton = document.createElement("button");
  stopButton.type = "button";
  stopButton.textContent = t("Ngừng xem");
  stopButton.addEventListener("click", () => {
    view.stop();
    tile.replaceWith(hubTile(entry));
  });
  tile.append(img, note, stopButton);
  return tile;
}

// renderHubStage syncs the stage with the hub state tile by tile, so a
// machine flipping online or offline never reloads the other machines'
// live streams.
function renderHubStage() {
  if (!hub) return;
  stage.dataset.mode = hub.mode;
  const shown = hub.showAssign && hub.mode === "list" ? []
    : hub.mode === "grid" ? hub.regions : hub.regions.filter(entry => machineKeyOf(entry) === hub.active);
  const byRegion = new Map(hub.regions.map(entry => [machineKeyOf(entry), entry]));
  for (const child of [...stage.children]) {
    if (child.dataset.kind === "assign") continue;
    const entry = byRegion.get(child.dataset.region);
    if (!entry || !shown.includes(entry)) {
      child._watchView?.stop();
      child.remove();
      continue;
    }
    // A live tile this page already holds is never swapped for the busy
    // placeholder: from the server's side our own claim looks "busy" too.
    // A watch tile is kept while its machine stays live: peeking is the
    // buyer's explicit choice, not a state the sync should undo.
    let wantKind;
    if (child.dataset.kind === "watch" && entry.live) wantKind = "watch";
    else if (!entry.live) wantKind = "off";
    else if (entry.busy && child.dataset.kind !== "live") wantKind = "busy";
    else wantKind = "live";
    // An offline tile also goes stale when its phone's reachability flips:
    // it must gain or lose its remote-open button.
    const staleOff = wantKind === "off" && Boolean(child.querySelector("button")) !== (entry.hostOnline ?? hub.hostOnline);
    if (child.dataset.kind !== wantKind || staleOff) {
      child._watchView?.stop();
      child.replaceWith(hubTile(entry));
    }
  }
  for (const entry of shown) {
    if (!stage.querySelector(`[data-region="${machineKeyOf(entry)}"]`)) stage.append(hubTile(entry));
  }
  // A floating key's assignment tile lives outside the region sync:
  // it is created on demand, claims a fresh machine itself, and is
  // adopted as that machine's tile when it reports back.
  if (hub.floating && hub.showAssign) {
    if (!hub.assignTile) {
      const tile = document.createElement("iframe");
      tile.src = `${location.pathname}#k=${encodeURIComponent(hub.key)}&assign=1&embed=1`;
      tile.title = t("Tìm máy trống");
      tile.allow = "autoplay; fullscreen";
      tile.allowFullscreen = true;
      tile.dataset.kind = "assign";
      hub.assignTile = tile;
    }
    if (hub.assignTile.parentElement !== stage) stage.append(hub.assignTile);
  } else if (hub.assignTile) {
    hub.assignTile.remove();
    hub.assignTile = null;
  }
  applyHubQuality();
}

function setHubMode(mode) {
  if (!hub || hub.mode === mode) return;
  hub.mode = mode;
  renderHubTabs();
  renderHubStage();
}

// applyHubQuality tells each live tile its scale: full for the machine in
// hand (the list-mode tile, or the grid tile last touched), the small step
// for background grid tiles so several streams stay light on the phone.
function applyHubQuality() {
  if (!hub) return;
  for (const frame of stage.querySelectorAll("iframe")) {
    const target = hub.mode === "list" || frame.dataset.region === hub.focus ? 1 : 0.55;
    frame.contentWindow?.postMessage({ antQuality: target }, location.origin);
  }
}

window.addEventListener("message", event => {
  if (!hub || event.origin !== location.origin) return;
  const frame = [...stage.querySelectorAll("iframe")]
    .find(candidate => candidate.contentWindow === event.source);
  if (!frame) return;
  if (event.data?.antFocus) hub.focus = frame.dataset.region;
  if (event.data?.antFocus || event.data?.antReady) applyHubQuality();
});

function exitHub(message) {
  if (!hub) return;
  clearInterval(hub.statusTimer);
  for (const child of stage.children) child._watchView?.stop();
  hub = null;
  clearInterval(keyTimer);
  clearTimeout(keyEndTimer);
  keyTime.hidden = true;
  stage.replaceChildren();
  machinesEl.hidden = true;
  workspaceEl.hidden = false;
  showJoinForm();
  joinError.textContent = message;
}

modeListButton.addEventListener("click", () => setHubMode("list"));
modeGridButton.addEventListener("click", () => setHubMode("grid"));
hubDisconnect.addEventListener("click", () => exitHub(t("Đã ngắt kết nối. Nhập key để kết nối lại.")));
// In fullscreen the control bar auto-hides, because the game's own
// navigation sits on the bottom edge the bar would cover. The •••
// pill brings it back for a few seconds; touching the bar itself
// also restarts the countdown.
const CONTROLS_HIDE_MS = 3500;
let controlsHideTimer = 0;

function fullscreenActive() {
  return Boolean(document.fullscreenElement || document.webkitFullscreenElement ||
    workspaceEl.classList.contains("pseudo-fullscreen"));
}

function armControlsHide() {
  clearTimeout(controlsHideTimer);
  if (!fullscreenActive()) return;
  controlsHideTimer = setTimeout(() => {
    if (fullscreenActive()) workspaceEl.dataset.controls = "hidden";
  }, CONTROLS_HIDE_MS);
}

function showControls() {
  workspaceEl.removeAttribute("data-controls");
  armControlsHide();
}

function resetControls() {
  clearTimeout(controlsHideTimer);
  workspaceEl.removeAttribute("data-controls");
}

fsMenu.addEventListener("click", () => {
  if (workspaceEl.dataset.controls === "hidden") showControls();
  else {
    workspaceEl.dataset.controls = "hidden";
    clearTimeout(controlsHideTimer);
  }
});
controlsEl.addEventListener("pointerdown", armControlsHide);
document.addEventListener("fullscreenchange", () => {
  if (fullscreenActive()) showControls();
  else resetControls();
});

// Fullscreen must keep the page's own touch layer: the video's
// native fullscreen (iPhone) plays the stream like a PiP clip with
// no way to control the game, so it is never used here. Paths: the
// standard API (Android Chrome), the webkit-prefixed one (older
// Safari), and — where elements cannot go fullscreen at all — a
// fixed-position fill of the workspace, which keeps both the touch
// surface and the control buttons usable. The hub stage gets no
// pseudo fill: its button lives outside the stage and would be
// covered by the overlay, leaving no way back.
function toggleFullscreen(element, allowPseudo) {
  if (document.fullscreenElement || document.webkitFullscreenElement) {
    const exit = document.exitFullscreen || document.webkitExitFullscreen;
    if (exit) Promise.resolve(exit.call(document)).catch(() => {});
    element.classList.remove("pseudo-fullscreen");
    resetControls();
    return;
  }
  if (element.classList.contains("pseudo-fullscreen")) {
    element.classList.remove("pseudo-fullscreen");
    resetControls();
    return;
  }
  const request = element.requestFullscreen || element.webkitRequestFullscreen;
  if (request) {
    Promise.resolve(request.call(element)).catch(() => {});
    return;
  }
  if (allowPseudo) {
    element.classList.add("pseudo-fullscreen");
    showControls();
  }
}

hubFullscreen.addEventListener("click", () => toggleFullscreen(stage, false));
fullscreenButton.addEventListener("click", () => toggleFullscreen(workspaceEl, true));

back.addEventListener("click", () => { cancelPointer(); send("back"); });
// Buyer problem report: files the description into the shop's
// usage journal together with the key and machine, so the owner
// sees the context instead of a bare "nó lỗi" over Zalo.
reportButton?.addEventListener("click", async () => {
  const text = prompt(t("Máy gặp vấn đề gì? Mô tả ngắn để shop hỗ trợ bạn:"));
  if (!text?.trim()) return;
  reportButton.disabled = true;
  try {
    const response = await fetch("/api/report", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ key: customerKey ?? "", region: keyRegion, host: keyHost, text: text.trim() }),
    });
    alert(response.ok ? t("Đã gửi báo lỗi — shop sẽ kiểm tra sớm nhất.") : t("Không gửi được báo lỗi, thử lại sau hoặc nhắn Zalo cho shop."));
  } catch {
    alert(t("Không gửi được báo lỗi, thử lại sau hoặc nhắn Zalo cho shop."));
  }
  reportButton.disabled = false;
});

disconnect.addEventListener("click", () => {
  if (singleWatch) {
    stopSingleWatch("");
    return;
  }
  userEnded = true;
  end(roomCode || customerKey
    ? t("Đã ngắt điều khiển. Tải lại trang và nhập mã để kết nối lại.")
    : t("Đã ngắt điều khiển. Tạo phiên mới trong Ant Container để kết nối lại."));
});
connect().catch(error => end(error.message || t("Không kết nối được phiên điều khiển.")));
