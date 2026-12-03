(() => {
  const qs = new URLSearchParams(window.location.search);
  const I18N = {
    vi: {
      pairTitle: "Kết nối với máy tính",
      pairSub: "Nhập địa chỉ máy tính và mã PIN 6 chữ số để bắt đầu.",
      lblServer: "Địa chỉ máy chủ",
      lblPin: "Mã PIN ghép đôi (6 số)",
      pairBtn: "Kết nối",
      newChat: "+ Cuộc trò chuyện mới",
      newChatTitle: "Cuộc trò chuyện mới",
      searchPh: "Tìm cuộc trò chuyện...",
      diffBtn: "Thay đổi",
      usageBtn: "Hạn mức",
      unpairBtn: "Ngắt",
      connecting: "Đang kết nối",
      connected: "Đã kết nối",
      reconnecting: "Đang kết nối lại",
      approvalBadge: "CẦN PHÊ DUYỆT",
      allowOnce: "Cho phép",
      allowAlways: "Luôn cho",
      deny: "Từ chối",
      composerPh: "Hỏi Antigravity...",
      welcomeTitle: "Tôi có thể giúp gì cho bạn?",
      welcomeSub: "Nhắn trực tiếp bên dưới hoặc mở danh sách bên trái để xem lại lịch sử.",
      sessionExpired: "Phiên kết nối hết hạn. Vui lòng ghép đôi lại.",
      invalidPair: "Vui lòng nhập URL và mã PIN đúng 6 số.",
      thinkingNow: "Đang suy luận...",
      executingNow: "Đang thực thi...",
      thoughtDone: "Đã suy luận",
      doneSteps: (n) => `Đã thực thi · ${n} bước`,
      noChanges: "Không có thay đổi.",
      noUsage: "Không có dữ liệu hạn mức",
      refresh: "Làm mới",
      usageTitle: "Hạn mức sử dụng",
      srcDesktop: "Máy tính",
      srcCli: "Dòng lệnh",
      srcMobile: "Điện thoại",
      branch: "Nhánh:",
      modes: ["An toàn", "Lập kế hoạch", "Tự sửa tệp", "Tự động"],
    },
    en: {
      pairTitle: "Connect to Computer",
      pairSub: "Enter your computer URL and 6-digit pairing PIN to start.",
      lblServer: "Server address",
      lblPin: "Pairing PIN (6 digits)",
      pairBtn: "Connect",
      newChat: "+ New chat",
      newChatTitle: "New conversation",
      searchPh: "Search conversations...",
      diffBtn: "Changes",
      usageBtn: "Quota",
      unpairBtn: "Disconnect",
      connecting: "Connecting",
      connected: "Connected",
      reconnecting: "Reconnecting",
      approvalBadge: "APPROVAL REQUIRED",
      allowOnce: "Allow once",
      allowAlways: "Always",
      deny: "Deny",
      composerPh: "Ask Antigravity...",
      welcomeTitle: "How can I help you?",
      welcomeSub: "Message below or open the menu on the left for past conversations.",
      sessionExpired: "Session expired. Please pair again.",
      invalidPair: "Enter a valid URL and 6-digit PIN.",
      thinkingNow: "Thinking...",
      executingNow: "Executing...",
      thoughtDone: "Thought process",
      doneSteps: (n) => `Completed · ${n} steps`,
      noChanges: "No uncommitted changes.",
      noUsage: "No quota data",
      refresh: "Refresh",
      usageTitle: "Model Quota",
      srcDesktop: "Desktop",
      srcCli: "CLI",
      srcMobile: "Mobile",
      branch: "Branch:",
      modes: ["Safe", "Plan", "Accept edits", "Auto"],
    }
  };

  const state = {
    baseUrl: localStorage.getItem("gr_url") || window.location.origin,
    token: localStorage.getItem("gr_token") || "",
    theme: localStorage.getItem("gr_theme") || "dark",
    lang: localStorage.getItem("gr_lang") || "vi",
    projects: [],
    models: [],
    conversations: [],
    sessionId: localStorage.getItem("gr_session") || "",
    ws: null,
    lastEventId: 0,
    reconnectDelay: 1000,
    running: false,
    assistantBubble: null,
    activityRow: null,
    pendingApproval: null,
    approvalTimerId: null,
  };

  const t = () => I18N[state.lang] || I18N.vi;
  document.documentElement.setAttribute("data-theme", state.theme);
  const $ = (id) => document.getElementById(id);

  function applyLang() {
    const tr = t();
    $("pair-title").textContent = tr.pairTitle;
    $("pair-sub").textContent = tr.pairSub;
    $("lbl-server").textContent = tr.lblServer;
    $("lbl-pin").textContent = tr.lblPin;
    $("pair-btn").textContent = tr.pairBtn;
    $("btn-new-chat").textContent = tr.newChat;
    $("history-search").placeholder = tr.searchPh;
    $("btn-open-diff").textContent = tr.diffBtn;
    $("btn-open-usage").textContent = tr.usageBtn;
    $("btn-unpair").textContent = tr.unpairBtn;
    $("lbl-approval-badge").textContent = tr.approvalBadge;
    $("btn-allow-once").textContent = tr.allowOnce;
    $("btn-allow-always").textContent = tr.allowAlways;
    $("btn-deny").textContent = tr.deny;
    $("prompt-input").placeholder = tr.composerPh;
    $("btn-refresh-diff").textContent = tr.refresh;
    $("lbl-usage-title").textContent = tr.usageTitle;
    $("btn-refresh-usage").textContent = tr.refresh;
    $("btn-lang").textContent = state.lang.toUpperCase();
    const opts = $("sel-mode").options;
    for (let i = 0; i < tr.modes.length && i < opts.length; i++) opts[i].textContent = tr.modes[i];
  }

  const pairScreen = $("pair-screen");
  const mainScreen = $("main-screen");
  const pairUrlInput = $("pair-url");
  const pairPinInput = $("pair-pin");
  const pairErr = $("pair-error");

  pairUrlInput.value = state.baseUrl;
  if (qs.get("pin")) {
    pairPinInput.value = qs.get("pin");
    try {
      const cleanUrl = window.location.pathname + window.location.hash;
      window.history.replaceState({}, document.title, cleanUrl);
    } catch {}
  }

  function setDrawerOpen(open) {
    $("history-drawer").classList.toggle("open", open);
    $("drawer-backdrop").classList.toggle("hidden", !open);
  }

  function showPanel(name) {
    ["chat", "diff", "usage"].forEach((tab) => $("tab-" + tab).classList.toggle("active", tab === name));
    setDrawerOpen(false);
    if (name === "diff") loadDiff();
    if (name === "usage") loadUsage();
  }

  function saveAuth(url, token) {
    state.baseUrl = url.replace(/\/+$/, "");
    state.token = token;
    localStorage.setItem("gr_url", state.baseUrl);
    localStorage.setItem("gr_token", state.token);
  }

  async function api(path, opts = {}) {
    const headers = Object.assign({ "Content-Type": "application/json" }, opts.headers || {});
    if (state.token) headers["Authorization"] = "Bearer " + state.token;
    const res = await fetch(state.baseUrl + path, Object.assign({}, opts, { headers }));
    const text = await res.text();
    let data = {};
    try { data = text ? JSON.parse(text) : {}; } catch { data = { raw: text }; }
    if (res.status === 401 && path !== "/api/pair") {
      showPairScreen(t().sessionExpired);
      throw new Error("Unauthorized");
    }
    if (!res.ok) throw new Error(data.error || data.message || ("HTTP " + res.status));
    return data;
  }

  function showPairScreen(msg) {
    if (state.ws) { try { state.ws.close(); } catch {} state.ws = null; }
    pairScreen.classList.add("active");
    mainScreen.classList.remove("active");
    if (msg) {
      pairErr.textContent = msg;
      pairErr.classList.remove("hidden");
    } else {
      pairErr.classList.add("hidden");
    }
  }

  async function showMainScreen() {
    pairScreen.classList.remove("active");
    mainScreen.classList.add("active");
    await Promise.all([loadProjects(), loadModels(), loadConversations()]);
    if (state.sessionId) connectWs(state.sessionId);
    else renderWelcome();
  }

  function renderWelcome() {
    const tr = t();
    $("chat-title").textContent = tr.newChatTitle;
    $("chat-feed").innerHTML = `<div class="muted" style="margin:auto;text-align:center;max-width:300px;line-height:1.6;">
      <strong style="color:var(--text);font-size:18px;display:block;margin-bottom:6px;">${esc(tr.welcomeTitle)}</strong>
      ${esc(tr.welcomeSub)}
    </div>`;
  }

  $("btn-theme").onclick = () => {
    state.theme = state.theme === "dark" ? "light" : "dark";
    localStorage.setItem("gr_theme", state.theme);
    document.documentElement.setAttribute("data-theme", state.theme);
  };
  $("btn-lang").onclick = () => {
    state.lang = state.lang === "vi" ? "en" : "vi";
    localStorage.setItem("gr_lang", state.lang);
    applyLang();
    renderConversations();
  };
  $("btn-drawer").onclick = () => { loadConversations(); setDrawerOpen(true); };
  $("drawer-backdrop").onclick = () => setDrawerOpen(false);
  $("btn-new-chat").onclick = () => startFreshChat();
  $("btn-top-new").onclick = () => startFreshChat();
  $("btn-open-diff").onclick = () => showPanel("diff");
  $("btn-open-usage").onclick = () => showPanel("usage");
  $("btn-back-chat-diff").onclick = () => showPanel("chat");
  $("btn-back-chat-usage").onclick = () => showPanel("chat");

  function startFreshChat() {
    if (state.ws) { try { state.ws.close(); } catch {} state.ws = null; }
    state.sessionId = "";
    state.lastEventId = 0;
    state.activityRow = null;
    state.assistantBubble = null;
    localStorage.removeItem("gr_session");
    renderWelcome();
    setDrawerOpen(false);
    showPanel("chat");
  }

  $("pair-btn").addEventListener("click", async () => {
    pairErr.classList.add("hidden");
    const url = pairUrlInput.value.trim().replace(/\/+$/, "");
    const pin = pairPinInput.value.trim();
    if (!url || pin.length !== 6) {
      pairErr.textContent = t().invalidPair;
      pairErr.classList.remove("hidden");
      return;
    }
    try {
      state.baseUrl = url;
      const data = await api("/api/pair", {
        method: "POST",
        body: JSON.stringify({ pin, device_name: "Web Browser" }),
      });
      saveAuth(url, data.access_token);
      await showMainScreen();
    } catch (e) {
      pairErr.textContent = e.message;
      pairErr.classList.remove("hidden");
    }
  });

  $("btn-unpair").addEventListener("click", () => {
    saveAuth(state.baseUrl, "");
    localStorage.removeItem("gr_session");
    state.sessionId = "";
    showPairScreen("");
  });

  async function loadProjects() {
    const data = await api("/api/projects");
    state.projects = data.projects || [];
    const sel = $("sel-project");
    sel.innerHTML = "";
    for (const p of state.projects) {
      const opt = document.createElement("option");
      opt.value = p.id;
      opt.textContent = p.name + (p.git_branch ? " (" + p.git_branch + ")" : "");
      sel.appendChild(opt);
    }
  }

  async function loadModels() {
    const data = await api("/api/models");
    state.models = data.models || [];
    const sel = $("sel-model");
    sel.innerHTML = "";
    for (const m of state.models) {
      const opt = document.createElement("option");
      opt.value = m.id;
      opt.textContent = m.name || m.id;
      if (m.id === data.default_model) opt.selected = true;
      sel.appendChild(opt);
    }
  }

  async function patchConfig() {
    if (!state.sessionId) return;
    await api(`/api/sessions/${encodeURIComponent(state.sessionId)}`, {
      method: "PATCH",
      body: JSON.stringify({ model: $("sel-model").value, mode: $("sel-mode").value }),
    });
  }
  $("sel-model").addEventListener("change", patchConfig);
  $("sel-mode").addEventListener("change", patchConfig);

  async function loadConversations() {
    const data = await api("/api/conversations");
    state.conversations = data.conversations || [];
    renderConversations();
  }

  function renderConversations() {
    const tr = t();
    const q = ($("history-search").value || "").trim().toLowerCase();
    const list = state.conversations.filter((c) => !q || (c.title || "").toLowerCase().includes(q) || (c.project_name || "").toLowerCase().includes(q));
    const el = $("conversations-list");
    el.innerHTML = "";
    for (const c of list) {
      const item = document.createElement("div");
      item.className = "conv-item" + (c.active_session_id === state.sessionId || c.id === state.sessionId ? " active" : "");
      const srcLabel = c.source === "desktop" ? tr.srcDesktop : (c.source === "cli" ? tr.srcCli : tr.srcMobile);
      item.innerHTML = `<div class="conv-title">${esc(c.title || c.project_name)}</div>
        <div class="conv-meta">${esc(c.project_name)} · ${srcLabel}</div>`;
      item.onclick = async () => {
        try {
          const res = await api(`/api/conversations/${encodeURIComponent(c.id)}/open`, { method: "POST" });
          state.sessionId = res.session_id;
          state.lastEventId = 0;
          localStorage.setItem("gr_session", state.sessionId);
          $("chat-title").textContent = res.title || c.title || "Antigravity";
          $("chat-feed").innerHTML = "";
          state.activityRow = null;
          state.assistantBubble = null;
          connectWs(state.sessionId);
          setDrawerOpen(false);
          showPanel("chat");
        } catch (err) {
          setDrawerOpen(false);
          showPanel("chat");
          handleEvent({ type: "error", message: err.message || "Error" });
        }
      };
      el.appendChild(item);
    }
  }
  $("history-search").addEventListener("input", renderConversations);

  function esc(s) {
    return String(s || "").replace(/[&<>"']/g, (c) => ({ "&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;" }[c]));
  }

  async function createSession(projectId) {
    const model = $("sel-model").value || "";
    const mode = $("sel-mode").value || "default";
    const res = await api("/api/sessions", {
      method: "POST",
      body: JSON.stringify({ project_id: projectId, model, mode }),
    });
    state.sessionId = res.session_id;
    state.lastEventId = 0;
    state.activityRow = null;
    state.assistantBubble = null;
    localStorage.setItem("gr_session", state.sessionId);
    $("chat-feed").innerHTML = "";
    connectWs(state.sessionId);
    loadConversations();
  }

  function connectWs(sessionId) {
    if (state.ws) { try { state.ws.close(); } catch {} }
    const wsBase = state.baseUrl.replace(/^http/i, "ws");
    const url = `${wsBase}/ws/sessions/${encodeURIComponent(sessionId)}`;
    const ws = new WebSocket(url);
    state.ws = ws;

    ws.onopen = () => {
      state.reconnectDelay = 1000;
      ws.send(JSON.stringify({ type: "auth", token: state.token, last_event_id: state.lastEventId }));
      $("ws-dot").className = "dot online";
      $("ws-label").textContent = t().connected;
    };

    ws.onmessage = (ev) => {
      try {
        const msg = JSON.parse(ev.data);
        if (msg.event_id && msg.event_id > state.lastEventId) state.lastEventId = msg.event_id;
        handleEvent(msg);
      } catch {}
    };

    ws.onclose = () => {
      $("ws-dot").className = "dot offline";
      $("ws-label").textContent = t().reconnecting;
      if (!state.token || !state.sessionId) return;
      const delay = state.reconnectDelay;
      state.reconnectDelay = Math.min(state.reconnectDelay * 2, 5000);
      setTimeout(() => {
        if (state.sessionId === sessionId && state.token) connectWs(sessionId);
      }, delay);
    };
  }

  function setRunning(flag) {
    state.running = flag;
    $("send-btn").classList.toggle("hidden", flag);
    $("stop-btn").classList.toggle("hidden", !flag);
  }

  function appendUserBubble(text) {
    if (!state.sessionId || $("chat-feed").querySelector(".muted")) $("chat-feed").innerHTML = "";
    const div = document.createElement("div");
    div.className = "msg user";
    div.textContent = text;
    $("chat-feed").appendChild(div);
    state.assistantBubble = null;
    finalizeActivityRow();
    scrollFeed();
  }

  function ensureActivityRow() {
    if (state.activityRow) return state.activityRow;
    const row = document.createElement("div");
    row.className = "muted";
    row.style.fontSize = "12.5px";
    row.style.padding = "2px 0";
    row._steps = 0;
    row._hasThought = false;
    $("chat-feed").appendChild(row);
    state.activityRow = row;
    return row;
  }

  function finalizeActivityRow() {
    const row = state.activityRow;
    if (!row) return;
    const tr = t();
    row.textContent = row._steps > 0 ? tr.doneSteps(row._steps) : tr.thoughtDone;
    state.activityRow = null;
  }

  function scrollFeed() {
    const f = $("chat-feed");
    f.scrollTop = f.scrollHeight;
  }

  function handleEvent(ev) {
    const tr = t();
    switch (ev.type) {
      case "history_replace":
        $("chat-feed").innerHTML = "";
        state.assistantBubble = null;
        state.activityRow = null;
        for (const item of ev.events || []) handleEvent(item);
        finalizeActivityRow();
        break;
      case "session_state":
        setRunning(ev.status === "running" || ev.status === "cancelling");
        if (ev.title) $("chat-title").textContent = ev.title;
        break;
      case "user_message":
        if (!ev.client_msg_id) appendUserBubble(ev.text || "");
        break;
      case "thought_delta": {
        const row = ensureActivityRow();
        row._hasThought = true;
        row.textContent = "● " + tr.thinkingNow;
        scrollFeed();
        break;
      }
      case "tool_call": {
        const row = ensureActivityRow();
        row._steps = (row._steps || 0) + 1;
        row.textContent = "● " + tr.executingNow;
        scrollFeed();
        break;
      }
      case "text_delta":
        finalizeActivityRow();
        if (!state.assistantBubble) {
          const b = document.createElement("div");
          b.className = "msg assistant";
          $("chat-feed").appendChild(b);
          state.assistantBubble = b;
        }
        state.assistantBubble.textContent += ev.text || "";
        scrollFeed();
        break;
      case "approval_required":
        showApproval(ev);
        break;
      case "approval_resolved":
        hideApproval();
        break;
      case "turn_complete":
        setRunning(false);
        finalizeActivityRow();
        state.assistantBubble = null;
        break;
      case "error":
        setRunning(false);
        finalizeActivityRow();
        const er = document.createElement("div");
        er.className = "error-box";
        er.textContent = ev.message || "Error";
        $("chat-feed").appendChild(er);
        scrollFeed();
        break;
    }
  }

  function showApproval(ev) {
    state.pendingApproval = ev.request_id;
    $("approval-title").textContent = ev.title || "";
    $("approval-detail").textContent = ev.detail || "";
    $("approval-card").classList.remove("hidden");
    let left = ev.timeout_seconds || 300;
    $("approval-timer").textContent = left + "s";
    if (state.approvalTimerId) clearInterval(state.approvalTimerId);
    state.approvalTimerId = setInterval(() => {
      left = Math.max(0, left - 1);
      $("approval-timer").textContent = left + "s";
      if (left <= 0) hideApproval();
    }, 1000);
  }

  function hideApproval() {
    state.pendingApproval = null;
    if (state.approvalTimerId) { clearInterval(state.approvalTimerId); state.approvalTimerId = null; }
    $("approval-card").classList.add("hidden");
  }

  document.querySelectorAll(".approval-actions button").forEach((btn) => {
    btn.addEventListener("click", () => {
      if (!state.ws || !state.pendingApproval) return;
      state.ws.send(JSON.stringify({
        type: "approval_response",
        request_id: state.pendingApproval,
        decision: btn.dataset.decision,
      }));
      hideApproval();
    });
  });

  $("prompt-input").addEventListener("keydown", (e) => {
    if (e.key === "Enter" && !e.shiftKey && !e.isComposing) {
      e.preventDefault();
      $("composer").requestSubmit();
    }
  });

  $("composer").addEventListener("submit", async (e) => {
    e.preventDefault();
    const text = $("prompt-input").value.trim();
    if (!text) return;
    try {
      if (!state.sessionId && state.projects.length > 0) {
        await createSession($("sel-project").value || state.projects[0].id);
      }
      if (!state.ws || state.ws.readyState !== WebSocket.OPEN) return;
      const cid = "web_" + Date.now();
      appendUserBubble(text);
      $("prompt-input").value = "";
      setRunning(true);
      state.ws.send(JSON.stringify({ type: "prompt", text, client_msg_id: cid }));
    } catch (err) {
      setRunning(false);
      handleEvent({ type: "error", message: err.message || "Error" });
    }
  });

  $("stop-btn").addEventListener("click", () => {
    if (state.ws && state.ws.readyState === WebSocket.OPEN) {
      state.ws.send(JSON.stringify({ type: "cancel" }));
    }
  });

  async function loadDiff() {
    const pid = $("sel-project").value;
    if (!pid) return;
    const data = await api(`/api/projects/${encodeURIComponent(pid)}/diff`);
    $("diff-branch").textContent = t().branch + " " + (data.branch || "-");
    const filesEl = $("diff-files");
    filesEl.innerHTML = "";
    for (const f of data.files || []) {
      const chip = document.createElement("div");
      chip.className = "card";
      chip.textContent = `${f.status}  ${f.path}`;
      filesEl.appendChild(chip);
    }
    $("diff-view").textContent = data.diff_text || t().noChanges;
  }

  async function loadUsage() {
    const data = await api("/api/usage");
    const container = $("usage-cards");
    container.innerHTML = "";
    const groups = data.parsed?.groups || [];
    if (groups.length === 0) {
      const pre = document.createElement("pre");
      pre.className = "card";
      pre.textContent = data.raw_text || t().noUsage;
      container.appendChild(pre);
      return;
    }
    for (const g of groups) {
      const card = document.createElement("div");
      card.className = "card";
      let html = `<strong>${esc(g.name)}</strong>`;
      for (const b of g.buckets || []) {
        const pct = Math.round((b.remaining_fraction || 0) * 100);
        html += `<div style="margin-top:8px;">
          <div style="display:flex;justify-content:space-between;font-size:12px;">
            <span>${esc(b.name)}</span><span>${b.disabled ? "disabled" : pct + "%"}</span>
          </div>
          <div class="progress"><div style="width:${b.disabled ? 0 : pct}%"></div></div>
        </div>`;
      }
      card.innerHTML = html;
      container.appendChild(card);
    }
  }

  $("btn-refresh-diff").addEventListener("click", loadDiff);
  $("btn-refresh-usage").addEventListener("click", loadUsage);

  applyLang();
  if (state.token) showMainScreen().catch(() => showPairScreen(""));
  else showPairScreen("");
})();
