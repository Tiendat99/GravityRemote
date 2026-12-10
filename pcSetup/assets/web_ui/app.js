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
      dangerBadge: "LỆNH NGUY HIỂM · CHỈ CHO PHÉP 1 LẦN",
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
      tabProject: "Theo dự án",
      tabRunning: "Đang chạy",
      tabRecent: "Gần đây",
      noRunning: "Không có phiên nào đang chạy.",
      copy: "Chép",
      copied: "Đã chép ✓",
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
      dangerBadge: "HIGH RISK · ALLOW ONCE ONLY",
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
      tabProject: "By project",
      tabRunning: "Running",
      tabRecent: "Recent",
      noRunning: "No active running sessions.",
      copy: "Copy",
      copied: "Copied ✓",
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
    drawerViewMode: localStorage.getItem("gr_drawer_mode") || "by_project",
    collapsedProjects: new Set(JSON.parse(localStorage.getItem("gr_collapsed_projs") || "[]")),
    ws: null,
    eventsWs: null,
    lastEventId: 0,
    reconnectDelay: 1000,
    running: false,
    assistantBubble: null,
    assistantRawText: "",
    activityRow: null,
    pendingApproval: null,
    approvalTimerId: null,
  };

  const t = () => I18N[state.lang] || I18N.vi;
  document.documentElement.setAttribute("data-theme", state.theme);
  const $ = (id) => document.getElementById(id);

  function el(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined && text !== null) node.textContent = String(text);
    return node;
  }

  function clearEl(node) {
    if (node) node.replaceChildren();
  }

  function isSafeHttpUrl(url) {
    return /^https?:\/\//i.test(String(url || "").trim());
  }

  function isSafeRelativeMediaUrl(url) {
    const s = String(url || "").trim();
    return s.startsWith("/") && !s.startsWith("//");
  }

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
    if ($("tab-mode-project")) $("tab-mode-project").textContent = tr.tabProject;
    if ($("tab-mode-running")) $("tab-mode-running").textContent = tr.tabRunning;
    if ($("tab-mode-recent")) $("tab-mode-recent").textContent = tr.tabRecent;
  }

  function setBtnSpin(btn, spinning, label) {
    if (!btn) return;
    if (spinning) {
      if (!btn._origNodes) {
        btn._origNodes = Array.from(btn.childNodes).map((n) => n.cloneNode(true));
      }
      btn.disabled = true;
      btn.classList.add("is-loading");
      const nodes = [el("span", "spinner")];
      if (label) nodes.push(el("span", "", label));
      btn.replaceChildren(...nodes);
    } else {
      btn.disabled = false;
      btn.classList.remove("is-loading");
      if (btn._origNodes) {
        btn.replaceChildren(...btn._origNodes);
        delete btn._origNodes;
      }
    }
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

  async function requestWsTicket() {
    try {
      const data = await api("/api/auth/ws-ticket", { method: "POST", body: "{}" });
      return data && data.ticket ? String(data.ticket) : "";
    } catch {
      return "";
    }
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
    connectEventsWs();
    await Promise.all([loadProjects(), loadModels(), loadConversations()]);
    if (state.sessionId) connectWs(state.sessionId);
    else renderWelcome();
  }

  async function connectEventsWs() {
    if (!state.token) return;
    if (state.eventsWs) { try { state.eventsWs.close(); } catch {} }
    const ticket = await requestWsTicket();
    const wsBase = state.baseUrl.replace(/^http/i, "ws");
    const wsUrl = ticket
      ? `${wsBase}/ws/events?ticket=${encodeURIComponent(ticket)}`
      : `${wsBase}/ws/events`;
    const ws = new WebSocket(wsUrl);
    state.eventsWs = ws;
    ws.onopen = () => {
      if (!ticket) {
        ws.send(JSON.stringify({ type: "auth", token: state.token }));
      }
    };
    ws.onmessage = (ev) => {
      try {
        const msg = JSON.parse(ev.data);
        if (msg.type === "projects_updated") loadProjects().catch(() => {});
        if (msg.type === "conversations_updated" || msg.type === "session_created" || msg.type === "session_closed") {
          loadConversations().catch(() => {});
        }
      } catch {}
    };
    ws.onclose = () => {
      if (state.token) setTimeout(() => { if (state.token) connectEventsWs(); }, 3000);
    };
  }

  function renderWelcome() {
    const tr = t();
    $("chat-title").textContent = tr.newChatTitle;
    const wrap = el("div", "muted");
    wrap.style.margin = "auto";
    wrap.style.textAlign = "center";
    wrap.style.maxWidth = "300px";
    wrap.style.lineHeight = "1.6";
    const title = el("strong", "", tr.welcomeTitle);
    title.style.color = "var(--text)";
    title.style.fontSize = "18px";
    title.style.display = "block";
    title.style.marginBottom = "6px";
    wrap.appendChild(title);
    wrap.appendChild(document.createTextNode(tr.welcomeSub));
    $("chat-feed").replaceChildren(wrap);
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
    const btn = $("pair-btn");
    setBtnSpin(btn, true, t().connecting);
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
    } finally {
      setBtnSpin(btn, false);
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
    clearEl(sel);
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
    clearEl(sel);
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
    $("sel-model").disabled = true;
    $("sel-mode").disabled = true;
    try {
      await api(`/api/sessions/${encodeURIComponent(state.sessionId)}`, {
        method: "PATCH",
        body: JSON.stringify({ model: $("sel-model").value, mode: $("sel-mode").value }),
      });
    } finally {
      $("sel-model").disabled = false;
      $("sel-mode").disabled = false;
    }
  }
  $("sel-model").addEventListener("change", patchConfig);
  $("sel-mode").addEventListener("change", patchConfig);

  async function loadConversations() {
    const data = await api("/api/conversations");
    state.conversations = data.conversations || [];
    renderConversations();
  }

  document.querySelectorAll(".drawer-tab").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.mode === state.drawerViewMode);
    btn.onclick = () => {
      state.drawerViewMode = btn.dataset.mode;
      localStorage.setItem("gr_drawer_mode", state.drawerViewMode);
      document.querySelectorAll(".drawer-tab").forEach((b) => b.classList.toggle("active", b === btn));
      renderConversations();
    };
  });

  function makeConvRow(c, showProjectPill) {
    const tr = t();
    const item = el("div", "conv-item" + (c.active_session_id === state.sessionId || c.id === state.sessionId ? " active" : ""));
    const isRunning = c.status === "running" || c.status === "initializing";
    const srcLabel = c.source === "desktop" ? tr.srcDesktop : (c.source === "cli" ? tr.srcCli : tr.srcMobile);
    const metaText = showProjectPill ? `${c.project_name || ""} · ${srcLabel}` : srcLabel;

    const titleEl = el("div", "conv-title");
    if (isRunning) {
      const dot = el("span", "live-dot");
      dot.style.marginRight = "6px";
      titleEl.appendChild(dot);
    }
    titleEl.appendChild(document.createTextNode(c.title || c.project_name || ""));
    const metaEl = el("div", "conv-meta", metaText);
    item.appendChild(titleEl);
    item.appendChild(metaEl);

    item.onclick = async () => {
      item.style.opacity = "0.65";
      const sp = el("span", "spinner");
      sp.style.marginTop = "4px";
      item.appendChild(sp);
      try {
        const res = await api(`/api/conversations/${encodeURIComponent(c.id)}/open`, { method: "POST" });
        state.sessionId = res.session_id;
        state.lastEventId = 0;
        localStorage.setItem("gr_session", state.sessionId);
        $("chat-title").textContent = res.title || c.title || "Antigravity";
        clearEl($("chat-feed"));
        state.activityRow = null;
        state.assistantBubble = null;
        state.assistantRawText = "";
        connectWs(state.sessionId);
        setDrawerOpen(false);
        showPanel("chat");
      } catch (err) {
        setDrawerOpen(false);
        showPanel("chat");
        handleEvent({ type: "error", message: err.message || "Error" });
      }
    };
    return item;
  }

  function renderConversations() {
    const tr = t();
    const q = ($("history-search").value || "").trim().toLowerCase();
    const list = state.conversations.filter((c) => !q || (c.title || "").toLowerCase().includes(q) || (c.project_name || "").toLowerCase().includes(q));
    const listEl = $("conversations-list");
    clearEl(listEl);

    if (state.drawerViewMode === "running") {
      const activeList = list.filter((c) => c.status === "running" || c.status === "initializing" || c.status === "idle");
      if (activeList.length === 0) {
        const empty = el("div", "muted", tr.noRunning);
        empty.style.padding = "12px";
        listEl.appendChild(empty);
        return;
      }
      for (const c of activeList) listEl.appendChild(makeConvRow(c, true));
      return;
    }

    if (state.drawerViewMode === "recent") {
      const sorted = [...list].sort((a, b) => (b.updated_at || "").localeCompare(a.updated_at || ""));
      for (const c of sorted) listEl.appendChild(makeConvRow(c, true));
      return;
    }

    const groups = new Map();
    for (const c of list) {
      const pid = c.project_id || c.project_name || "other";
      if (!groups.has(pid)) groups.set(pid, { id: pid, name: c.project_name || "Other", items: [] });
      groups.get(pid).items.push(c);
    }
    for (const g of groups.values()) {
      const hasRunning = g.items.some((i) => i.status === "running" || i.status === "initializing");
      const collapsed = !q && !hasRunning && state.collapsedProjects.has(g.id);
      const hdr = el("div", "proj-group-hdr");
      const left = el("div", "proj-group-left");
      left.appendChild(el("span", "proj-chevron" + (collapsed ? "" : " open"), "▶"));
      const nameSpan = el("span", "", g.name);
      nameSpan.style.overflow = "hidden";
      nameSpan.style.textOverflow = "ellipsis";
      nameSpan.style.whiteSpace = "nowrap";
      left.appendChild(nameSpan);
      if (hasRunning) left.appendChild(el("span", "live-dot"));
      hdr.appendChild(left);
      hdr.appendChild(el("span", "", String(g.items.length)));
      hdr.onclick = () => {
        if (state.collapsedProjects.has(g.id)) state.collapsedProjects.delete(g.id);
        else state.collapsedProjects.add(g.id);
        localStorage.setItem("gr_collapsed_projs", JSON.stringify([...state.collapsedProjects]));
        renderConversations();
      };
      listEl.appendChild(hdr);
      if (!collapsed) {
        for (const c of g.items) listEl.appendChild(makeConvRow(c, false));
      }
    }
  }
  $("history-search").addEventListener("input", renderConversations);

  /**
   * 100% DOM-safe inline Markdown renderer (zero HTML string concatenation / zero innerHTML).
   * Strictly blocks javascript:, data:, vbscript:, and raw HTML tags (rendered as inert text).
   */
  function appendInlineMd(parent, raw) {
    const str = String(raw || "");
    const tokenRe = /!\[([^\]]*)\]\(([^)]+)\)|\[([^\]]+)\]\(([^)]+)\)|`([^`]+)`|\*\*\*([^*]+)\*\*\*|\*\*([^*]+)\*\*|~~([^~]+)~~|\*([^*]+)\*/g;
    let lastIdx = 0;
    let match;

    while ((match = tokenRe.exec(str)) !== null) {
      if (match.index > lastIdx) {
        parent.appendChild(document.createTextNode(str.slice(lastIdx, match.index)));
      }
      if (match[1] !== undefined && match[2] !== undefined) {
        // Image ![alt](src)
        const alt = match[1];
        const src = match[2].trim();
        let resolved = "";
        if (isSafeHttpUrl(src) || isSafeRelativeMediaUrl(src)) {
          resolved = src;
        } else if (!/^[a-z][a-z0-9+.-]*:/i.test(src)) {
          resolved = `${state.baseUrl}/api/media?path=${encodeURIComponent(src)}&token=${encodeURIComponent(state.token)}`;
        }
        if (resolved) {
          const img = el("img", "md-img");
          img.src = resolved;
          img.alt = alt;
          img.loading = "lazy";
          parent.appendChild(img);
        } else {
          parent.appendChild(document.createTextNode(match[0]));
        }
      } else if (match[3] !== undefined && match[4] !== undefined) {
        // Link [label](href)
        const label = match[3];
        const href = match[4].trim();
        if (isSafeHttpUrl(href)) {
          const a = el("a", "", label);
          a.href = href;
          a.target = "_blank";
          a.rel = "noopener noreferrer";
          parent.appendChild(a);
        } else if (/^file:\/\//i.test(href)) {
          const chip = el("span", "md-file-chip", "📄 " + label);
          chip.title = href;
          parent.appendChild(chip);
        } else {
          // Reject javascript:, vbscript:, data: links as plain text
          parent.appendChild(document.createTextNode(label));
        }
      } else if (match[5] !== undefined) {
        parent.appendChild(el("code", "", match[5]));
      } else if (match[6] !== undefined) {
        const strong = el("strong");
        strong.appendChild(el("em", "", match[6]));
        parent.appendChild(strong);
      } else if (match[7] !== undefined) {
        parent.appendChild(el("strong", "", match[7]));
      } else if (match[8] !== undefined) {
        parent.appendChild(el("del", "", match[8]));
      } else if (match[9] !== undefined) {
        parent.appendChild(el("em", "", match[9]));
      }
      lastIdx = tokenRe.lastIndex;
    }

    if (lastIdx < str.length) {
      parent.appendChild(document.createTextNode(str.slice(lastIdx)));
    }
  }

  /**
   * 100% DOM-safe block Markdown renderer returning a DocumentFragment.
   */
  function renderMarkdownDom(md) {
    const tr = t();
    const frag = document.createDocumentFragment();
    const lines = String(md || "").replace(/\r\n/g, "\n").split("\n");
    let i = 0;

    while (i < lines.length) {
      const line = lines[i];

      // Fenced code block
      if (line.trim().startsWith("```")) {
        const lang = line.trim().slice(3).trim();
        const codeLines = [];
        i++;
        while (i < lines.length && !lines[i].trim().startsWith("```")) {
          codeLines.push(lines[i]);
          i++;
        }
        if (i < lines.length) i++;
        const codeText = codeLines.join("\n");

        const wrap = el("div", "md-code-wrap");
        const hdr = el("div", "md-code-hdr");
        hdr.appendChild(el("span", "", lang || "code"));
        const copyBtn = el("button", "md-copy-btn", tr.copy);
        copyBtn.type = "button";
        copyBtn.onclick = () => {
          navigator.clipboard?.writeText(codeText);
          copyBtn.textContent = t().copied;
          setTimeout(() => { copyBtn.textContent = t().copy; }, 1400);
        };
        hdr.appendChild(copyBtn);
        const pre = el("pre");
        pre.appendChild(el("code", "", codeText));
        wrap.appendChild(hdr);
        wrap.appendChild(pre);
        frag.appendChild(wrap);
        continue;
      }

      // GFM Table
      if (line.includes("|") && i + 1 < lines.length && /^\s*\|?[\s:-]+\|[\s|:-]*$/.test(lines[i + 1])) {
        const splitRow = (r) => r.trim().replace(/^\||\|$/g, "").split("|").map((c) => c.trim());
        const headers = splitRow(line);
        i += 2;
        const rows = [];
        while (i < lines.length && lines[i].includes("|") && lines[i].trim() !== "") {
          rows.push(splitRow(lines[i]));
          i++;
        }
        const wrap = el("div", "md-table-wrap");
        const table = el("table", "md-table");
        const thead = el("thead");
        const trHead = el("tr");
        for (const h of headers) {
          const th = el("th");
          appendInlineMd(th, h);
          trHead.appendChild(th);
        }
        thead.appendChild(trHead);
        table.appendChild(thead);

        const tbody = el("tbody");
        for (const r of rows) {
          const trRow = el("tr");
          for (let idx = 0; idx < headers.length; idx++) {
            const td = el("td");
            appendInlineMd(td, r[idx] || "");
            trRow.appendChild(td);
          }
          tbody.appendChild(trRow);
        }
        table.appendChild(tbody);
        wrap.appendChild(table);
        frag.appendChild(wrap);
        continue;
      }

      // GitHub Callout
      const calloutMatch = line.match(/^>\s*\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\]\s*(.*)$/i);
      if (calloutMatch) {
        const kind = calloutMatch[1].toUpperCase();
        const cls = kind === "WARNING" ? "warn" : (kind === "CAUTION" ? "err" : "");
        const bodyLines = [calloutMatch[2]];
        i++;
        while (i < lines.length && lines[i].startsWith(">")) {
          bodyLines.push(lines[i].replace(/^>\s?/, ""));
          i++;
        }
        const box = el("div", "md-callout" + (cls ? " " + cls : ""));
        box.appendChild(el("strong", "", kind));
        box.appendChild(document.createElement("br"));
        bodyLines.forEach((bl, idx) => {
          if (idx > 0) box.appendChild(document.createElement("br"));
          appendInlineMd(box, bl);
        });
        frag.appendChild(box);
        continue;
      }

      // Headings
      if (/^#{1,3}\s+/.test(line)) {
        const lvl = line.match(/^(#{1,3})/)[1].length;
        const h = el("h" + lvl);
        appendInlineMd(h, line.replace(/^#{1,3}\s+/, ""));
        frag.appendChild(h);
        i++;
        continue;
      }

      // Task list
      if (/^\s*[-*]\s+\[[ xX]\]\s+/.test(line)) {
        const ul = el("ul");
        while (i < lines.length && /^\s*[-*]\s+\[[ xX]\]\s+/.test(lines[i])) {
          const checked = /\[[xX]\]/.test(lines[i]);
          const txt = lines[i].replace(/^\s*[-*]\s+\[[ xX]\]\s+/, "");
          const li = el("li");
          li.appendChild(document.createTextNode((checked ? "☑ " : "☐ ")));
          appendInlineMd(li, txt);
          ul.appendChild(li);
          i++;
        }
        frag.appendChild(ul);
        continue;
      }

      // Unordered list
      if (/^\s*[-*]\s+/.test(line)) {
        const ul = el("ul");
        while (i < lines.length && /^\s*[-*]\s+/.test(lines[i])) {
          const li = el("li");
          appendInlineMd(li, lines[i].replace(/^\s*[-*]\s+/, ""));
          ul.appendChild(li);
          i++;
        }
        frag.appendChild(ul);
        continue;
      }

      // Ordered list
      if (/^\s*\d+\.\s+/.test(line)) {
        const ol = el("ol");
        while (i < lines.length && /^\s*\d+\.\s+/.test(lines[i])) {
          const li = el("li");
          appendInlineMd(li, lines[i].replace(/^\s*\d+\.\s+/, ""));
          ol.appendChild(li);
          i++;
        }
        frag.appendChild(ol);
        continue;
      }

      if (line.trim() === "") {
        i++;
        continue;
      }

      const p = el("p");
      appendInlineMd(p, line);
      frag.appendChild(p);
      i++;
    }

    return frag;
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
    clearEl($("chat-feed"));
    connectWs(state.sessionId);
    loadConversations();
  }

  async function connectWs(sessionId) {
    if (state.ws) { try { state.ws.close(); } catch {} }
    const ticket = await requestWsTicket();
    const wsBase = state.baseUrl.replace(/^http/i, "ws");
    const url = ticket
      ? `${wsBase}/ws/sessions/${encodeURIComponent(sessionId)}?ticket=${encodeURIComponent(ticket)}&last_event_id=${state.lastEventId}`
      : `${wsBase}/ws/sessions/${encodeURIComponent(sessionId)}`;
    const ws = new WebSocket(url);
    state.ws = ws;

    ws.onopen = () => {
      state.reconnectDelay = 1000;
      if (!ticket) {
        ws.send(JSON.stringify({ type: "auth", token: state.token, last_event_id: state.lastEventId }));
      }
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
    if (!state.sessionId || $("chat-feed").querySelector(".muted")) clearEl($("chat-feed"));
    const div = el("div", "msg user", text);
    $("chat-feed").appendChild(div);
    state.assistantBubble = null;
    finalizeActivityRow();
    scrollFeed();
  }

  function ensureActivityRow() {
    if (state.activityRow) return state.activityRow;
    const row = el("div", "muted");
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
        clearEl($("chat-feed"));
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
          const b = el("div", "msg assistant md-body");
          $("chat-feed").appendChild(b);
          state.assistantBubble = b;
          state.assistantRawText = "";
        }
        state.assistantRawText += ev.text || "";
        state.assistantBubble.replaceChildren(renderMarkdownDom(state.assistantRawText));
        scrollFeed();
        break;
      case "media_block": {
        const rawUrl = String(ev.url || "");
        const url = isSafeRelativeMediaUrl(rawUrl)
          ? `${state.baseUrl}${rawUrl}?token=${encodeURIComponent(state.token)}`
          : (isSafeHttpUrl(rawUrl) ? rawUrl : "");
        if (url) {
          const img = el("img", "md-img");
          img.src = url;
          img.alt = ev.alt || "Image";
          $("chat-feed").appendChild(img);
          scrollFeed();
        }
        break;
      }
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
        state.assistantRawText = "";
        break;
      case "error": {
        setRunning(false);
        finalizeActivityRow();
        const er = el("div", "error-box", ev.message || "Error");
        $("chat-feed").appendChild(er);
        scrollFeed();
        break;
      }
    }
  }

  function showApproval(ev) {
    const tr = t();
    state.pendingApproval = ev.request_id;
    $("lbl-approval-badge").textContent = ev.is_dangerous ? tr.dangerBadge : tr.approvalBadge;
    $("approval-title").textContent = ev.title || "";
    $("approval-detail").textContent = ev.detail || "";
    const actionsEl = document.querySelector(".approval-actions");
    clearEl(actionsEl);
    const opts = Array.isArray(ev.options) && ev.options.length > 0
      ? ev.options.map((o) => typeof o === "string"
        ? { optionId: o, name: o === "allow_once" ? tr.allowOnce : (o === "allow_always" ? tr.allowAlways : (o === "deny" ? tr.deny : o)), kind: o }
        : { optionId: o.optionId || o.kind || "allow_once", name: o.name || o.optionId || "Option", kind: o.kind || "" })
      : [
          { optionId: "allow_once", name: tr.allowOnce, kind: "allow_once" },
          { optionId: "allow_always", name: tr.allowAlways, kind: "allow_always" },
          { optionId: "deny", name: tr.deny, kind: "reject_once" },
        ];
    for (const opt of opts) {
      const k = (opt.kind || "").toLowerCase();
      if (ev.clamp_to_allow_once && k.includes("always")) continue;
      const btn = el(
        "button",
        "btn " + (k.includes("reject") || k === "deny" ? "btn-deny" : (k.includes("always") ? "btn-always" : "btn-allow")),
        opt.name
      );
      btn.type = "button";
      btn.onclick = () => {
        if (!state.ws || !state.pendingApproval) return;
        state.ws.send(JSON.stringify({
          type: "approval_response",
          request_id: state.pendingApproval,
          decision: opt.optionId,
        }));
        hideApproval();
      };
      actionsEl.appendChild(btn);
    }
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
    const btn = $("btn-refresh-diff");
    setBtnSpin(btn, true);
    try {
      const data = await api(`/api/projects/${encodeURIComponent(pid)}/diff`);
      $("diff-branch").textContent = t().branch + " " + (data.branch || "-");
      const filesEl = $("diff-files");
      clearEl(filesEl);
      for (const f of data.files || []) {
        filesEl.appendChild(el("div", "card", `${f.status}  ${f.path}`));
      }
      $("diff-view").textContent = data.diff_text || t().noChanges;
    } finally {
      setBtnSpin(btn, false);
    }
  }

  async function loadUsage() {
    const btn = $("btn-refresh-usage");
    setBtnSpin(btn, true);
    try {
      const data = await api("/api/usage");
      const container = $("usage-cards");
      clearEl(container);
      const groups = data.parsed?.groups || [];
      if (groups.length === 0) {
        container.appendChild(el("pre", "card", data.raw_text || t().noUsage));
        return;
      }
      for (const g of groups) {
        const card = el("div", "card");
        card.appendChild(el("strong", "", g.name || ""));
        for (const b of g.buckets || []) {
          const pct = Math.max(0, Math.min(100, Math.round((b.remaining_fraction || 0) * 100)));
          const block = el("div");
          block.style.marginTop = "8px";

          const row = el("div");
          row.style.display = "flex";
          row.style.justifyContent = "space-between";
          row.style.fontSize = "12px";
          row.appendChild(el("span", "", b.name || ""));
          row.appendChild(el("span", "", b.disabled ? "disabled" : pct + "%"));
          block.appendChild(row);

          const prog = el("div", "progress");
          const bar = el("div");
          bar.style.width = (b.disabled ? 0 : pct) + "%";
          prog.appendChild(bar);
          block.appendChild(prog);

          card.appendChild(block);
        }
        container.appendChild(card);
      }
    } finally {
      setBtnSpin(btn, false);
    }
  }

  $("btn-refresh-diff").addEventListener("click", loadDiff);
  $("btn-refresh-usage").addEventListener("click", loadUsage);

  applyLang();
  if (state.token) showMainScreen().catch(() => showPairScreen(""));
  else showPairScreen("");
})();
