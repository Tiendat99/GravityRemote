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
      if (!btn.dataset.orig) btn.dataset.orig = btn.innerHTML;
      btn.disabled = true;
      btn.classList.add("is-loading");
      btn.innerHTML = `<span class="spinner"></span>${label ? "<span>" + esc(label) + "</span>" : ""}`;
    } else {
      btn.disabled = false;
      btn.classList.remove("is-loading");
      if (btn.dataset.orig) { btn.innerHTML = btn.dataset.orig; delete btn.dataset.orig; }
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

  function connectEventsWs() {
    if (!state.token) return;
    if (state.eventsWs) { try { state.eventsWs.close(); } catch {} }
    const wsBase = state.baseUrl.replace(/^http/i, "ws");
    const ws = new WebSocket(`${wsBase}/ws/events`);
    state.eventsWs = ws;
    ws.onopen = () => {
      ws.send(JSON.stringify({ type: "auth", token: state.token }));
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
    const item = document.createElement("div");
    const isRunning = c.status === "running" || c.status === "initializing";
    item.className = "conv-item" + (c.active_session_id === state.sessionId || c.id === state.sessionId ? " active" : "");
    const srcLabel = c.source === "desktop" ? tr.srcDesktop : (c.source === "cli" ? tr.srcCli : tr.srcMobile);
    const meta = showProjectPill ? `${esc(c.project_name)} · ${srcLabel}` : srcLabel;
    item.innerHTML = `<div class="conv-title">${isRunning ? '<span class="live-dot" style="margin-right:6px;"></span>' : ""}${esc(c.title || c.project_name)}</div>
      <div class="conv-meta">${meta}</div>`;
    item.onclick = async () => {
      item.style.opacity = "0.65";
      item.insertAdjacentHTML("beforeend", '<span class="spinner" style="margin-top:4px;"></span>');
      try {
        const res = await api(`/api/conversations/${encodeURIComponent(c.id)}/open`, { method: "POST" });
        state.sessionId = res.session_id;
        state.lastEventId = 0;
        localStorage.setItem("gr_session", state.sessionId);
        $("chat-title").textContent = res.title || c.title || "Antigravity";
        $("chat-feed").innerHTML = "";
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
    let list = state.conversations.filter((c) => !q || (c.title || "").toLowerCase().includes(q) || (c.project_name || "").toLowerCase().includes(q));
    const el = $("conversations-list");
    el.innerHTML = "";

    if (state.drawerViewMode === "running") {
      const activeList = list.filter((c) => c.status === "running" || c.status === "initializing" || c.status === "idle");
      if (activeList.length === 0) {
        el.innerHTML = `<div class="muted" style="padding:12px;">${esc(tr.noRunning)}</div>`;
        return;
      }
      for (const c of activeList) el.appendChild(makeConvRow(c, true));
      return;
    }

    if (state.drawerViewMode === "recent") {
      const sorted = [...list].sort((a, b) => (b.updated_at || "").localeCompare(a.updated_at || ""));
      for (const c of sorted) el.appendChild(makeConvRow(c, true));
      return;
    }

    // Group by project with Expand/Collapse
    const groups = new Map();
    for (const c of list) {
      const pid = c.project_id || c.project_name || "other";
      if (!groups.has(pid)) groups.set(pid, { id: pid, name: c.project_name || "Other", items: [] });
      groups.get(pid).items.push(c);
    }
    for (const g of groups.values()) {
      const hasRunning = g.items.some((i) => i.status === "running" || i.status === "initializing");
      const collapsed = !q && !hasRunning && state.collapsedProjects.has(g.id);
      const hdr = document.createElement("div");
      hdr.className = "proj-group-hdr";
      hdr.innerHTML = `<div class="proj-group-left">
        <span class="proj-chevron ${collapsed ? "" : "open"}">▶</span>
        <span style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">${esc(g.name)}</span>
        ${hasRunning ? '<span class="live-dot"></span>' : ""}
      </div><span>${g.items.length}</span>`;
      hdr.onclick = () => {
        if (state.collapsedProjects.has(g.id)) state.collapsedProjects.delete(g.id);
        else state.collapsedProjects.add(g.id);
        localStorage.setItem("gr_collapsed_projs", JSON.stringify([...state.collapsedProjects]));
        renderConversations();
      };
      el.appendChild(hdr);
      if (!collapsed) {
        for (const c of g.items) el.appendChild(makeConvRow(c, false));
      }
    }
  }
  $("history-search").addEventListener("input", renderConversations);

  function esc(s) {
    return String(s || "").replace(/[&<>"']/g, (c) => ({ "&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;" }[c]));
  }

  function renderInlineMd(raw) {
    let s = esc(raw);
    s = s.replace(/!\[([^\]]*)\]\(([^)]+)\)/g, (_, alt, src) => {
      const url = src.startsWith("http") || src.startsWith("/")
        ? src
        : `${state.baseUrl}/api/media?path=${encodeURIComponent(src)}&token=${encodeURIComponent(state.token)}`;
      return `<img class="md-img" src="${esc(url)}" alt="${alt}" loading="lazy" />`;
    });
    s = s.replace(/\[([^\]]+)\]\(([^)]+)\)/g, (_, label, href) => {
      if (/^https?:\/\//i.test(href)) {
        return `<a href="${esc(href)}" target="_blank" rel="noopener noreferrer">${label}</a>`;
      }
      if (/^file:\/\//i.test(href)) {
        return `<span class="md-file-chip" title="${esc(href)}">📄 ${label}</span>`;
      }
      return label;
    });
    s = s.replace(/`([^`]+)`/g, "<code>$1</code>");
    s = s.replace(/\*\*\*([^*]+)\*\*\*/g, "<strong><em>$1</em></strong>");
    s = s.replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>");
    s = s.replace(/~~([^~]+)~~/g, "<del>$1</del>");
    s = s.replace(/(^|[^*])\*([^*]+)\*/g, "$1<em>$2</em>");
    return s;
  }

  function renderMarkdownSafe(md) {
    const tr = t();
    const lines = String(md || "").replace(/\r\n/g, "\n").split("\n");
    let html = "";
    let i = 0;
    while (i < lines.length) {
      const line = lines[i];
      if (line.trim().startsWith("```")) {
        const lang = line.trim().slice(3).trim();
        const codeLines = [];
        i++;
        while (i < lines.length && !lines[i].trim().startsWith("```")) {
          codeLines.push(lines[i]);
          i++;
        }
        if (i < lines.length) i++;
        const code = codeLines.join("\n");
        html += `<div class="md-code-wrap"><div class="md-code-hdr"><span>${esc(lang || "code")}</span><button type="button" class="md-copy-btn">${esc(tr.copy)}</button></div><pre><code>${esc(code)}</code></pre></div>`;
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
        html += `<div class="md-table-wrap"><table class="md-table"><thead><tr>${headers.map((h) => `<th>${renderInlineMd(h)}</th>`).join("")}</tr></thead><tbody>${rows.map((r) => `<tr>${headers.map((_, idx) => `<td>${renderInlineMd(r[idx] || "")}</td>`).join("")}</tr>`).join("")}</tbody></table></div>`;
        continue;
      }
      // Callout
      const calloutMatch = line.match(/^>\s*\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\]\s*(.*)$/i);
      if (calloutMatch) {
        const kind = calloutMatch[1].toUpperCase();
        const cls = (kind === "WARNING") ? "warn" : (kind === "CAUTION" ? "err" : "");
        const body = [calloutMatch[2]];
        i++;
        while (i < lines.length && lines[i].startsWith(">")) {
          body.push(lines[i].replace(/^>\s?/, ""));
          i++;
        }
        html += `<div class="md-callout ${cls}"><strong>${esc(kind)}</strong><br/>${renderInlineMd(body.join("\n")).replace(/\n/g, "<br/>")}</div>`;
        continue;
      }
      if (/^#{1,3}\s+/.test(line)) {
        const lvl = line.match(/^(#{1,3})/)[1].length;
        html += `<h${lvl}>${renderInlineMd(line.replace(/^#{1,3}\s+/, ""))}</h${lvl}>`;
        i++;
        continue;
      }
      if (/^\s*[-*]\s+\[[ xX]\]\s+/.test(line)) {
        html += "<ul>";
        while (i < lines.length && /^\s*[-*]\s+\[[ xX]\]\s+/.test(lines[i])) {
          const checked = /\[[xX]\]/.test(lines[i]);
          const txt = lines[i].replace(/^\s*[-*]\s+\[[ xX]\]\s+/, "");
          html += `<li>${checked ? "☑" : "☐"} ${renderInlineMd(txt)}</li>`;
          i++;
        }
        html += "</ul>";
        continue;
      }
      if (/^\s*[-*]\s+/.test(line)) {
        html += "<ul>";
        while (i < lines.length && /^\s*[-*]\s+/.test(lines[i])) {
          html += `<li>${renderInlineMd(lines[i].replace(/^\s*[-*]\s+/, ""))}</li>`;
          i++;
        }
        html += "</ul>";
        continue;
      }
      if (/^\s*\d+\.\s+/.test(line)) {
        html += "<ol>";
        while (i < lines.length && /^\s*\d+\.\s+/.test(lines[i])) {
          html += `<li>${renderInlineMd(lines[i].replace(/^\s*\d+\.\s+/, ""))}</li>`;
          i++;
        }
        html += "</ol>";
        continue;
      }
      if (line.trim() === "") { i++; continue; }
      html += `<p>${renderInlineMd(line)}</p>`;
      i++;
    }
    return html;
  }

  function wireCopyButtons(root) {
    root.querySelectorAll(".md-copy-btn").forEach((b) => {
      b.onclick = () => {
        const code = b.closest(".md-code-wrap")?.querySelector("code")?.textContent || "";
        navigator.clipboard?.writeText(code);
        b.textContent = t().copied;
        setTimeout(() => { b.textContent = t().copy; }, 1400);
      };
    });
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
          b.className = "msg assistant md-body";
          $("chat-feed").appendChild(b);
          state.assistantBubble = b;
          state.assistantRawText = "";
        }
        state.assistantRawText += ev.text || "";
        state.assistantBubble.innerHTML = renderMarkdownSafe(state.assistantRawText);
        wireCopyButtons(state.assistantBubble);
        scrollFeed();
        break;
      case "media_block": {
        const url = ev.url && ev.url.startsWith("/")
          ? `${state.baseUrl}${ev.url}?token=${encodeURIComponent(state.token)}`
          : (ev.url || "");
        if (url) {
          const img = document.createElement("img");
          img.className = "md-img";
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
    const tr = t();
    state.pendingApproval = ev.request_id;
    $("approval-title").textContent = ev.title || "";
    $("approval-detail").textContent = ev.detail || "";
    const actionsEl = document.querySelector(".approval-actions");
    actionsEl.innerHTML = "";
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
      const btn = document.createElement("button");
      const k = (opt.kind || "").toLowerCase();
      btn.className = "btn " + (k.includes("reject") || k === "deny" ? "btn-deny" : (k.includes("always") ? "btn-always" : "btn-allow"));
      btn.textContent = opt.name;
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
      filesEl.innerHTML = "";
      for (const f of data.files || []) {
        const chip = document.createElement("div");
        chip.className = "card";
        chip.textContent = `${f.status}  ${f.path}`;
        filesEl.appendChild(chip);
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
