(() => {
  const qs = new URLSearchParams(window.location.search);
  const I18N = {
    vi: {
      pairTitle: "Kết nối với máy tính",
      pairSub: "Quét mã QR PWA Magic-Link trên ứng dụng Gravity Remote PC để ghép đôi tự động.",
      pairWaitingSas: "Xác nhận mã 6 ký tự dưới đây khớp với màn hình máy tính rồi bấm Chấp nhận:",
      pairNoCrypto: "Cần mở bằng địa chỉ bảo mật HTTPS hoặc localhost để hoàn tất ghép đôi.",
      pairRejected: "Yêu cầu ghép đôi đã bị từ chối hoặc hết hạn. Hãy quét lại mã QR mới trên PC.",
      newChat: "+ Cuộc trò chuyện mới",
      newChatTitle: "Cuộc trò chuyện mới",
      searchPh: "Tìm cuộc trò chuyện...",
      diffBtn: "Diff/Git",
      usageBtn: "Quota",
      termBtn: "Task",
      unpairBtn: "Ngắt",
      connecting: "Đang kết nối",
      connected: "Đã kết nối",
      reconnecting: "Đang kết nối lại",
      approvalBadge: "CẦN PHÊ DUYỆT",
      dangerBadge: "LỆNH NGUY HIỂM · CHỈ CHO PHÉP 1 LẦN",
      allowOnce: "Cho phép",
      allowAlways: "Luôn cho",
      deny: "Từ chối",
      composerPh: "Hỏi AI CLI...",
      welcomeTitle: "Tôi có thể giúp gì cho bạn?",
      welcomeSub: "Chọn AI (Claude / Codex / Antigravity) và nhắn trực tiếp bên dưới.",
      sessionExpired: "Phiên kết nối hết hạn. Vui lòng ghép đôi lại.",
      invalidPair: "Liên kết ghép đôi không hợp lệ. Vui lòng quét lại mã QR trên PC.",
      thinkingNow: "Đang suy luận...",
      executingNow: "Đang thực thi...",
      thoughtDone: "Đã suy luận",
      doneSteps: (n) => `Đã thực thi · ${n} bước`,
      noChanges: "Không có thay đổi.",
      noUsage: "Không có dữ liệu hạn mức",
      refresh: "Làm mới",
      usageTitle: "Hạn mức sử dụng (Đa CLI)",
      termTitle: "Task Terminal",
      srcDesktop: "Máy tính",
      srcCli: "Dòng lệnh",
      srcMobile: "Điện thoại",
      modes: ["An toàn", "Lập kế hoạch", "Tự sửa tệp", "Tự động"],
      tabProject: "Theo dự án",
      tabRunning: "Đang chạy",
      tabRecent: "Gần đây",
      noRunning: "Không có phiên nào đang chạy.",
      copy: "Chép",
      copied: "Đã chép ✓",
      allClis: "Tất cả",
      handoffBtn: "⇄ Chuyển AI",
      handoffPrompt: "Chuyển sang AI nào? (claude_code / codex / antigravity)",
      pushOn: "🔔 Thông báo: Bật",
      pushOff: "🔔 Thông báo",
      lockOn: "🔒 Face ID: Bật",
      lockOff: "🔒 Face ID",
      lockTitle: "Mở khóa Gravity Remote",
      lockSub: "Xác thực Face ID / Touch ID để tiếp tục truy cập.",
      unlockBtn: "Mở khóa Face ID / Touch ID",
      mermaidDiagram: "Sơ đồ",
      mermaidSource: "Mã nguồn",
      stageAll: "Stage All",
      suggestMsg: "AI Commit Msg",
      commitBtn: "Commit",
      pullBtn: "Pull",
      pushBtn: "Push",
      commitPh: "Thông điệp commit...",
      noTasks: "Không có task khả dụng",
      wtIsolate: "Nhánh cô lập",
      wtCarry: "Mang sửa dở",
      wtMoveBtn: "⎇ Tách nhánh",
      wtMergeBtn: "Gộp nhánh",
      wtDelBtn: "Xóa nhánh",
      voiceListening: "Đang nghe...",
      voiceUnsupported: "Trình duyệt chưa hỗ trợ nhập giọng nói."
    },
    en: {
      pairTitle: "Connect to Computer",
      pairSub: "Scan the QR code on Gravity Remote PC to pair automatically.",
      pairWaitingSas: "Confirm this 6-character code matches your PC screen, then click Accept:",
      pairNoCrypto: "Browser requires HTTPS or localhost to finish secure pairing.",
      pairRejected: "Pairing request rejected or expired. Scan a fresh QR code on PC.",
      newChat: "+ New chat",
      newChatTitle: "New conversation",
      searchPh: "Search conversations...",
      diffBtn: "Diff/Git",
      usageBtn: "Quota",
      termBtn: "Task",
      unpairBtn: "Disconnect",
      connecting: "Connecting",
      connected: "Connected",
      reconnecting: "Reconnecting",
      approvalBadge: "APPROVAL REQUIRED",
      dangerBadge: "HIGH RISK · ALLOW ONCE ONLY",
      allowOnce: "Allow once",
      allowAlways: "Always",
      deny: "Deny",
      composerPh: "Ask AI CLI...",
      welcomeTitle: "How can I help you?",
      welcomeSub: "Pick an AI (Claude / Codex / Antigravity) and start chatting below.",
      sessionExpired: "Session expired. Please pair again.",
      invalidPair: "Invalid pairing link. Please scan a fresh QR code on your PC.",
      thinkingNow: "Thinking...",
      executingNow: "Executing...",
      thoughtDone: "Thought process",
      doneSteps: (n) => `Completed · ${n} steps`,
      noChanges: "No uncommitted changes.",
      noUsage: "No quota data",
      refresh: "Refresh",
      usageTitle: "Multi-CLI Quota",
      termTitle: "Task Terminal",
      srcDesktop: "Desktop",
      srcCli: "CLI",
      srcMobile: "Mobile",
      modes: ["Safe", "Plan", "Accept edits", "Auto"],
      tabProject: "By project",
      tabRunning: "Running",
      tabRecent: "Recent",
      noRunning: "No active running sessions.",
      copy: "Copy",
      copied: "Copied ✓",
      allClis: "All",
      handoffBtn: "⇄ Switch AI",
      handoffPrompt: "Switch to which AI? (claude_code / codex / antigravity)",
      pushOn: "🔔 Alerts: On",
      pushOff: "🔔 Alerts",
      lockOn: "🔒 Face ID: On",
      lockOff: "🔒 Face ID",
      lockTitle: "Unlock Gravity Remote",
      lockSub: "Authenticate with Face ID / Touch ID to continue.",
      unlockBtn: "Unlock Face ID / Touch ID",
      mermaidDiagram: "Diagram",
      mermaidSource: "Source",
      stageAll: "Stage All",
      suggestMsg: "AI Commit Msg",
      commitBtn: "Commit",
      pullBtn: "Pull",
      pushBtn: "Push",
      commitPh: "Commit message...",
      noTasks: "No runnable tasks",
      wtIsolate: "Isolated branch",
      wtCarry: "Carry changes",
      wtMoveBtn: "⎇ Split branch",
      wtMergeBtn: "Merge branch",
      wtDelBtn: "Delete branch",
      voiceListening: "Listening...",
      voiceUnsupported: "Voice input is not supported in this browser."
    }
  };

  const PROVIDER_META = {
    antigravity: { badge: "AGY", cls: "agy", label: "Antigravity" },
    claude_code: { badge: "CLD", cls: "cld", label: "Claude Code" },
    codex: { badge: "CDX", cls: "cdx", label: "Codex" }
  };

  const state = {
    baseUrl: localStorage.getItem("gr_url") || window.location.origin,
    token: localStorage.getItem("gr_token") || "",
    theme: localStorage.getItem("gr_theme") || "dark",
    lang: localStorage.getItem("gr_lang") || "vi",
    provider: localStorage.getItem("gr_provider") || "antigravity",
    allProvidersFilter: localStorage.getItem("gr_all_providers") === "1",
    providers: [],
    projects: [],
    models: [],
    modelsByProvider: {},
    defaultModelByProvider: {},
    conversations: [],
    sessionId: localStorage.getItem("gr_session") || "",
    drawerViewMode: localStorage.getItem("gr_drawer_mode") || "by_project",
    collapsedProjects: new Set(JSON.parse(localStorage.getItem("gr_collapsed_projs") || "[]")),
    ws: null,
    eventsWs: null,
    taskWs: null,
    smartRunWs: null,
    psTermWs: null,
    activeSmartRunId: "",
    activeTerminalId: "",
    searchAbort: null,
    lastEventId: 0,
    reconnectDelay: 1000,
    running: false,
    assistantBubble: null,
    assistantRawText: "",
    activityRow: null,
    pendingApproval: null,
    approvalTimerId: null,
    pushSubId: localStorage.getItem("gr_push_sub_id") || "",
    webAuthnCredId: localStorage.getItem("gr_webauthn_cred") || "",
    locked: false,
    lastHiddenAt: 0,
    worktreeBranch: "",
    worktreePath: "",
    voiceRec: null,
    voiceListening: false,
    voiceLocale: "",
    voiceBaseDraft: ""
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

  function providerMeta(id) {
    const key = String(id || "").trim();
    if (PROVIDER_META[key]) return PROVIDER_META[key];
    const clean = key || "ai";
    return {
      badge: clean.slice(0, 3).toUpperCase(),
      cls: "custom",
      label: clean.replace(/_/g, " "),
    };
  }

  function pickFailoverTarget(currentId) {
    if (state.failoverHint && state.failoverHint.from_provider === currentId && state.failoverHint.target_provider) {
      return state.failoverHint.target_provider;
    }
    const candidates = (state.providers || []).filter(
      (p) => p && p.id !== currentId && p.enabled !== false && p.installed !== false
    );
    const authed = candidates.find((p) => String(p.auth_state || "").toLowerCase() === "authenticated");
    const chosen = authed || candidates[0];
    if (chosen && chosen.id) return chosen.id;
    return currentId === "claude_code" ? "codex" : "claude_code";
  }

  async function startArenaRun(projectId, promptText, providers, carryChanges = false) {
    return api("/api/arena/start", {
      method: "POST",
      body: JSON.stringify({
        project_id: projectId,
        prompt: promptText,
        providers: providers || [],
        carry_changes: !!carryChanges,
      }),
    });
  }

  async function getArenaRun(arenaId) {
    return api(`/api/arena/${encodeURIComponent(arenaId)}`);
  }

  async function pickArenaWinner(arenaId, winner, dryRun = false) {
    return api(`/api/arena/${encodeURIComponent(arenaId)}/pick`, {
      method: "POST",
      body: JSON.stringify({ winner, dry_run: !!dryRun }),
    });
  }

  async function cancelArenaRun(arenaId) {
    return api(`/api/arena/${encodeURIComponent(arenaId)}`, { method: "DELETE" });
  }

  function updateTopbarProviderBadge() {
    const meta = providerMeta(state.provider);
    const badge = $("active-provider-badge");
    if (!badge) return;
    badge.textContent = meta.badge;
    badge.className = "prov-chip " + meta.cls;
  }

  function applyLang() {
    const tr = t();
    $("pair-title").textContent = tr.pairTitle;
    $("pair-sub").textContent = tr.pairSub;
    if ($("lbl-sas-prompt")) $("lbl-sas-prompt").textContent = tr.pairWaitingSas;
    $("btn-new-chat").textContent = tr.newChat;
    $("history-search").placeholder = tr.searchPh;
    $("btn-open-diff").textContent = tr.diffBtn;
    $("btn-open-usage").textContent = tr.usageBtn;
    if ($("btn-open-terminal")) $("btn-open-terminal").textContent = tr.termBtn;
    $("btn-unpair").textContent = tr.unpairBtn;
    $("lbl-approval-badge").textContent = tr.approvalBadge;
    $("btn-allow-once").textContent = tr.allowOnce;
    $("btn-allow-always").textContent = tr.allowAlways;
    $("btn-deny").textContent = tr.deny;
    $("prompt-input").placeholder = tr.composerPh;
    $("btn-refresh-diff").textContent = tr.refresh;
    $("lbl-usage-title").textContent = tr.usageTitle;
    $("btn-refresh-usage").textContent = tr.refresh;
    if ($("lbl-term-title")) $("lbl-term-title").textContent = tr.termTitle;
    if ($("btn-handoff")) $("btn-handoff").textContent = tr.handoffBtn;
    if ($("btn-git-stage")) $("btn-git-stage").textContent = tr.stageAll;
    if ($("btn-git-suggest")) $("btn-git-suggest").textContent = tr.suggestMsg;
    if ($("btn-git-commit")) $("btn-git-commit").textContent = tr.commitBtn;
    if ($("btn-git-pull")) $("btn-git-pull").textContent = tr.pullBtn;
    if ($("btn-git-push")) $("btn-git-push").textContent = tr.pushBtn;
    if ($("git-commit-msg")) $("git-commit-msg").placeholder = tr.commitPh;
    if ($("lbl-wt-isolate")) $("lbl-wt-isolate").textContent = tr.wtIsolate;
    if ($("lbl-wt-carry")) $("lbl-wt-carry").textContent = tr.wtCarry;
    if ($("btn-wt-carry")) $("btn-wt-carry").textContent = tr.wtMoveBtn;
    if ($("btn-wt-merge")) $("btn-wt-merge").textContent = tr.wtMergeBtn;
    if ($("btn-wt-delete")) $("btn-wt-delete").textContent = tr.wtDelBtn;
    if ($("voice-status-lbl")) $("voice-status-lbl").textContent = tr.voiceListening;
    if ($("lock-title")) $("lock-title").textContent = tr.lockTitle;
    if ($("lock-sub")) $("lock-sub").textContent = tr.lockSub;
    if ($("btn-unlock-biometric")) $("btn-unlock-biometric").textContent = tr.unlockBtn;
    $("btn-lang").textContent = state.lang.toUpperCase();
    const opts = $("sel-mode").options;
    for (let i = 0; i < tr.modes.length && i < opts.length; i++) opts[i].textContent = tr.modes[i];
    if ($("tab-mode-project")) $("tab-mode-project").textContent = tr.tabProject;
    if ($("tab-mode-running")) $("tab-mode-running").textContent = tr.tabRunning;
    if ($("tab-mode-recent")) $("tab-mode-recent").textContent = tr.tabRecent;
    updatePwaControlButtons();
    updateTopbarProviderBadge();
  }

  function updatePwaControlButtons() {
    const tr = t();
    const pushBtn = $("btn-web-push");
    if (pushBtn) {
      pushBtn.textContent = state.pushSubId ? tr.pushOn : tr.pushOff;
      pushBtn.classList.toggle("active", Boolean(state.pushSubId));
    }
    const lockBtn = $("btn-webauthn-lock");
    if (lockBtn) {
      lockBtn.textContent = state.webAuthnCredId ? tr.lockOn : tr.lockOff;
      lockBtn.classList.toggle("active", Boolean(state.webAuthnCredId));
    }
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
  const pairErr = $("pair-error");
  const pairSasBox = $("pair-sas-box");
  const pairSasCode = $("pair-sas-code");
  if (!state.baseUrl && /^https?:/i.test(window.location.origin)) {
    state.baseUrl = window.location.origin;
  }

  function setDrawerOpen(open) {
    $("history-drawer").classList.toggle("open", open);
    $("drawer-backdrop").classList.toggle("hidden", !open);
  }

  function showPanel(name) {
    ["chat", "diff", "usage", "terminal"].forEach((tab) => {
      const panel = $("tab-" + tab);
      if (panel) panel.classList.toggle("active", tab === name);
    });
    setDrawerOpen(false);
    if (name === "diff") loadDiff();
    if (name === "usage") loadUsage();
    if (name === "terminal") loadTasks();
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
    if (res.status === 401 && !path.startsWith("/api/pair")) {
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
    if (state.webAuthnCredId) {
      showLockOverlay();
    }
    connectEventsWs();
    await Promise.all([loadProviders(), loadProjects(), loadModels(), loadConversations()]);
    const deepSession = qs.get("session");
    const deepProv = qs.get("provider");
    if (deepProv && PROVIDER_META[deepProv]) {
      setActiveProvider(deepProv);
    }
    if (deepSession) {
      state.sessionId = deepSession;
      localStorage.setItem("gr_session", deepSession);
      connectWs(deepSession);
    } else if (state.sessionId) {
      connectWs(state.sessionId);
    } else {
      renderWelcome();
    }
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
        if (msg.type === "projects_updated" || msg.type === "project_git_updated") {
          loadProjects().catch(() => {});
        }
        if (msg.type === "providers_updated") {
          loadProviders().catch(() => {});
          loadModels().catch(() => {});
        }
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
    renderProviderPills();
    renderConversations();
  };
  $("btn-drawer").onclick = () => { loadConversations(); setDrawerOpen(true); };
  $("drawer-backdrop").onclick = () => setDrawerOpen(false);
  $("btn-new-chat").onclick = () => startFreshChat();
  $("btn-top-new").onclick = () => startFreshChat();
  $("btn-open-diff").onclick = () => showPanel("diff");
  $("btn-open-usage").onclick = () => showPanel("usage");
  if ($("btn-open-terminal")) $("btn-open-terminal").onclick = () => showPanel("terminal");
  $("btn-back-chat-diff").onclick = () => showPanel("chat");
  $("btn-back-chat-usage").onclick = () => showPanel("chat");
  if ($("btn-back-chat-term")) $("btn-back-chat-term").onclick = () => showPanel("chat");

  function draftStorageKey() {
    const pid = ($("sel-project") && $("sel-project").value) || "default";
    return `gr_draft_${pid}_${state.sessionId || "new"}`;
  }

  function saveComposerDraft() {
    if (!$("prompt-input")) return;
    localStorage.setItem(draftStorageKey(), $("prompt-input").value || "");
  }

  function restoreComposerDraft() {
    if (!$("prompt-input")) return;
    $("prompt-input").value = localStorage.getItem(draftStorageKey()) || "";
  }

  function updateWorktreeUi() {
    const badge = $("worktree-badge");
    const wtBar = $("worktree-bar");
    const hasWt = Boolean(state.worktreeBranch);
    if (badge) {
      badge.textContent = hasWt ? ("⎇ " + state.worktreeBranch) : "";
      badge.classList.toggle("hidden", !hasWt);
    }
    if (wtBar) {
      wtBar.classList.toggle("hidden", !state.sessionId);
    }
    if ($("wt-bar-branch")) {
      $("wt-bar-branch").textContent = hasWt ? ("⎇ " + state.worktreeBranch) : "";
      $("wt-bar-branch").classList.toggle("hidden", !hasWt);
    }
    if ($("btn-wt-carry")) $("btn-wt-carry").classList.toggle("hidden", hasWt || !state.sessionId);
    if ($("btn-wt-merge")) $("btn-wt-merge").classList.toggle("hidden", !hasWt);
    if ($("btn-wt-delete")) $("btn-wt-delete").classList.toggle("hidden", !hasWt);
  }

  function syncActiveSessionMetaFromList() {
    if (!state.sessionId) {
      state.worktreeBranch = "";
      state.worktreePath = "";
      updateWorktreeUi();
      return;
    }
    const found = (state.sessionsCache || []).find((s) => s.id === state.sessionId);
    state.worktreeBranch = (found && found.worktree_branch) || "";
    state.worktreePath = (found && found.worktree_path) || "";
    updateWorktreeUi();
  }

  function startFreshChat() {
    if (state.ws) { try { state.ws.close(); } catch {} state.ws = null; }
    state.sessionId = "";
    state.worktreeBranch = "";
    state.worktreePath = "";
    state.lastEventId = 0;
    state.activityRow = null;
    state.assistantBubble = null;
    localStorage.removeItem("gr_session");
    renderWelcome();
    updateWorktreeUi();
    restoreComposerDraft();
    setDrawerOpen(false);
    showPanel("chat");
  }

  async function computeMagicHmacHex(otpt, challengeId, deviceName) {
    const enc = new TextEncoder();
    const key = await window.crypto.subtle.importKey(
      "raw",
      enc.encode(otpt),
      { name: "HMAC", hash: "SHA-256" },
      false,
      ["sign"],
    );
    const sig = await window.crypto.subtle.sign(
      "HMAC",
      key,
      enc.encode(`${challengeId}:${deviceName}`),
    );
    return Array.from(new Uint8Array(sig))
      .map((b) => b.toString(16).padStart(2, "0"))
      .join("");
  }

  async function runPwaMagicLink(challengeId, otpt) {
    pairErr.classList.add("hidden");
    if (pairSasBox) pairSasBox.classList.add("hidden");
    if (!window.crypto || !window.crypto.subtle) {
      showPairScreen(t().pairNoCrypto);
      return;
    }
    const baseUrl = (state.baseUrl || window.location.origin).replace(/\/+$/, "");
    state.baseUrl = baseUrl;
    const deviceName = "Gravity PWA (" + (navigator.platform || "Web") + ")";
    try {
      const hmacHex = await computeMagicHmacHex(otpt, challengeId, deviceName);
      const ex = await api("/api/pair/pwa/exchange", {
        method: "POST",
        body: JSON.stringify({
          challenge_id: challengeId,
          otpt,
          hmac: hmacHex,
          device_name: deviceName,
        }),
      });
      if (pairSasBox && pairSasCode) {
        pairSasCode.textContent = ex.sas || "------";
        pairSasBox.classList.remove("hidden");
      }
      for (let i = 0; i < 100; i++) {
        await new Promise((r) => setTimeout(r, 1200));
        const res = await fetch(`${baseUrl}/api/pair/v2/poll/${encodeURIComponent(ex.challenge_id)}`);
        const data = await res.json().catch(() => ({}));
        if (res.status === 200 && data && data.access_token) {
          if (pairSasBox) pairSasBox.classList.add("hidden");
          saveAuth(baseUrl, data.access_token);
          await showMainScreen();
          return;
        }
        if (res.status === 403 || res.status === 404) {
          throw new Error(t().pairRejected);
        }
      }
      throw new Error(t().pairRejected);
    } catch (e) {
      if (pairSasBox) pairSasBox.classList.add("hidden");
      showPairScreen(e.message || t().pairRejected);
    }
  }

  $("btn-unpair").addEventListener("click", () => {
    saveAuth(state.baseUrl, "");
    localStorage.removeItem("gr_session");
    state.sessionId = "";
    showPairScreen("");
  });

  function setActiveProvider(provId) {
    state.provider = provId;
    localStorage.setItem("gr_provider", provId);
    updateTopbarProviderBadge();
    renderProviderPills();
    populateModelsForCurrentProvider();
    renderConversations();
  }

  function renderProviderPills() {
    const wrap = $("provider-pills");
    if (!wrap) return;
    clearEl(wrap);
    const list = state.providers.length > 0
      ? state.providers
      : (state.provider ? [{ id: state.provider, enabled: true, installed: true }] : []);
    for (const p of list) {
      const meta = providerMeta(p.id);
      const btn = el("button", "provider-pill" + (!state.allProvidersFilter && state.provider === p.id ? " active" : ""), meta.badge + " · " + meta.label);
      btn.type = "button";
      btn.disabled = p.enabled === false || p.installed === false;
      btn.onclick = () => {
        state.allProvidersFilter = false;
        localStorage.setItem("gr_all_providers", "0");
        setActiveProvider(p.id);
      };
      wrap.appendChild(btn);
    }
    if (list.length > 1) {
      const allBtn = el("button", "provider-pill" + (state.allProvidersFilter ? " active" : ""), t().allClis);
      allBtn.type = "button";
      allBtn.onclick = () => {
        state.allProvidersFilter = !state.allProvidersFilter;
        localStorage.setItem("gr_all_providers", state.allProvidersFilter ? "1" : "0");
        renderProviderPills();
        renderConversations();
      };
      wrap.appendChild(allBtn);
    }
  }

  async function loadProviders() {
    try {
      const data = await api("/api/providers");
      state.providers = data.providers || [];
      state.customProviders = data.custom_providers || [];
      state.failoverHint = data.failover_hint || null;
      const effectiveDefault = data.effective_default_provider || data.default_provider;
      if (effectiveDefault && !localStorage.getItem("gr_provider")) {
        state.provider = effectiveDefault;
      }
    } catch {
      state.providers = [];
      state.customProviders = [];
      state.failoverHint = null;
    }
    updateTopbarProviderBadge();
    renderProviderPills();
  }

  async function loadProjects() {
    const data = await api("/api/projects");
    state.projects = data.projects || [];
    const sel = $("sel-project");
    const prev = sel.value;
    clearEl(sel);
    for (const p of state.projects) {
      const opt = document.createElement("option");
      opt.value = p.id;
      opt.textContent = p.name + (p.git_branch ? " (" + p.git_branch + ")" : "");
      sel.appendChild(opt);
    }
    if (prev && state.projects.some((p) => p.id === prev)) sel.value = prev;
  }

  function populateModelsForCurrentProvider() {
    const sel = $("sel-model");
    clearEl(sel);
    const list = (state.modelsByProvider && state.modelsByProvider[state.provider]) || state.models || [];
    const defId = (state.defaultModelByProvider && state.defaultModelByProvider[state.provider]) || "";
    for (const m of list) {
      const opt = document.createElement("option");
      opt.value = m.id;
      opt.textContent = m.name || m.id;
      if (m.id === defId) opt.selected = true;
      sel.appendChild(opt);
    }
  }

  async function loadModels() {
    const data = await api("/api/models?provider=all");
    state.models = data.models || [];
    state.modelsByProvider = data.models_by_provider || {};
    state.defaultModelByProvider = data.default_model_by_provider || {};
    populateModelsForCurrentProvider();
  }

  async function patchConfig() {
    if (!state.sessionId) return;
    $("sel-model").disabled = true;
    $("sel-mode").disabled = true;
    try {
      await api(`/api/sessions/${encodeURIComponent(state.sessionId)}`, {
        method: "PATCH",
        body: JSON.stringify({
          model: $("sel-model").value,
          mode: $("sel-mode").value,
          reasoning_effort: $("sel-effort") ? ($("sel-effort").value || null) : null
        }),
      });
    } finally {
      $("sel-model").disabled = false;
      $("sel-mode").disabled = false;
    }
  }
  $("sel-model").addEventListener("change", patchConfig);
  $("sel-mode").addEventListener("change", patchConfig);
  if ($("sel-effort")) $("sel-effort").addEventListener("change", patchConfig);

  if ($("btn-handoff")) {
    $("btn-handoff").addEventListener("click", async () => {
      if (!state.sessionId) return;
      const target = window.prompt(t().handoffPrompt, pickFailoverTarget(state.provider));
      if (!target || !target.trim()) return;
      const btn = $("btn-handoff");
      setBtnSpin(btn, true);
      try {
        const res = await api(`/api/sessions/${encodeURIComponent(state.sessionId)}/handoff`, {
          method: "POST",
          body: JSON.stringify({ target_provider: target.trim() })
        });
        state.sessionId = res.session_id;
        localStorage.setItem("gr_session", state.sessionId);
        if (res.provider) setActiveProvider(res.provider);
        clearEl($("chat-feed"));
        connectWs(state.sessionId);
        loadConversations().catch(() => {});
        setDrawerOpen(false);
      } catch (e) {
        handleEvent({ type: "error", message: e.message });
      } finally {
        setBtnSpin(btn, false);
      }
    });
  }

  async function loadConversations() {
    const [convData, sessData] = await Promise.all([
      api("/api/conversations?provider=all"),
      api("/api/sessions").catch(() => ({ sessions: [] }))
    ]);
    state.conversations = convData.conversations || [];
    state.sessionsCache = sessData.sessions || [];
    syncActiveSessionMetaFromList();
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

    const rowTop = el("div");
    rowTop.style.display = "flex";
    rowTop.style.alignItems = "center";
    rowTop.style.justifyContent = "space-between";
    rowTop.style.gap = "6px";

    const titleEl = el("div", "conv-title", c.title || c.project_name || "Session");
    titleEl.style.flex = "1";
    rowTop.appendChild(titleEl);
    if (isRunning) rowTop.appendChild(el("span", "live-dot"));

    const metaRow = el("div", "conv-meta");
    const pm = providerMeta(c.provider || "antigravity");
    metaRow.appendChild(el("span", "prov-chip " + pm.cls, pm.badge));
    metaRow.appendChild(document.createTextNode(metaText));

    item.appendChild(rowTop);
    item.appendChild(metaRow);
    item.onclick = async () => {
      try {
        if (c.provider) setActiveProvider(c.provider);
        const opened = await api(`/api/conversations/${encodeURIComponent(c.id)}/open`, {
          method: "POST",
          body: JSON.stringify({ provider: c.provider || state.provider }),
        });
        state.sessionId = opened.session_id;
        state.lastEventId = 0;
        localStorage.setItem("gr_session", state.sessionId);
        if (opened.project_id) $("sel-project").value = opened.project_id;
        $("chat-title").textContent = c.title || c.project_name || tr.newChatTitle;
        clearEl($("chat-feed"));
        state.assistantBubble = null;
        state.activityRow = null;
        setDrawerOpen(false);
        showPanel("chat");
        connectWs(state.sessionId);
      } catch (e) {
        handleEvent({ type: "error", message: e.message });
      }
    };
    return item;
  }

  function renderConversations() {
    const tr = t();
    const q = $("history-search").value.trim().toLowerCase();
    const listEl = $("conversations-list");
    clearEl(listEl);

    const filtered = state.conversations
      .filter((c) => state.allProvidersFilter || !c.provider || c.provider === state.provider)
      .filter((c) => !q || (c.title || "").toLowerCase().includes(q) || (c.project_name || "").toLowerCase().includes(q));

    if (state.drawerViewMode === "running") {
      const running = filtered
        .filter((c) => c.status === "running" || c.status === "initializing" || c.status === "cancelling")
        .sort((a, b) => String(b.updated_at || "").localeCompare(String(a.updated_at || "")));
      if (running.length === 0) {
        const empty = el("div", "muted", tr.noRunning);
        empty.style.padding = "14px 8px";
        listEl.appendChild(empty);
        return;
      }
      for (const c of running) listEl.appendChild(makeConvRow(c, true));
      return;
    }

    if (state.drawerViewMode === "recent") {
      const sorted = [...filtered].sort((a, b) => String(b.updated_at || "").localeCompare(String(a.updated_at || "")));
      for (const c of sorted) listEl.appendChild(makeConvRow(c, true));
      return;
    }

    const groups = new Map();
    const sorted = [...filtered].sort((a, b) => String(b.updated_at || "").localeCompare(String(a.updated_at || "")));
    for (const c of sorted) {
      const gid = c.project_id || c.project_name || "general";
      if (!groups.has(gid)) {
        groups.set(gid, { id: gid, name: c.project_name || "General", items: [] });
      }
      groups.get(gid).items.push(c);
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
  let searchDebounce = null;
  $("history-search").addEventListener("input", () => {
    renderConversations();
    const rawQ = $("history-search").value.trim();
    const box = $("search-hits-box");
    if (!box) return;
    if (rawQ.length < 2) {
      if (state.searchAbort) { state.searchAbort.abort(); state.searchAbort = null; }
      clearEl(box);
      box.classList.add("hidden");
      return;
    }
    if (searchDebounce) clearTimeout(searchDebounce);
    searchDebounce = setTimeout(async () => {
      if (state.searchAbort) state.searchAbort.abort();
      const ctrl = new AbortController();
      state.searchAbort = ctrl;
      try {
        const res = await fetch(`${state.baseUrl}/api/search?q=${encodeURIComponent(rawQ)}&limit=12&cancel_key=pwa`, {
          headers: state.token ? { Authorization: `Bearer ${state.token}` } : {},
          signal: ctrl.signal
        });
        if (!res.ok) return;
        const data = await res.json();
        clearEl(box);
        const hits = data.hits || [];
        if (hits.length === 0) {
          box.classList.add("hidden");
          return;
        }
        for (const h of hits) {
          const row = el("div", "search-hit-row");
          const top = el("div", "row-gap-xs");
          const pmeta = providerMeta(h.provider);
          top.appendChild(el("span", "prov-chip " + pmeta.cls, pmeta.badge));
          top.appendChild(el("strong", "", h.title || h.session_id));
          row.appendChild(top);
          row.appendChild(el("div", "muted", h.snippet || ""));
          box.appendChild(row);
        }
        box.classList.remove("hidden");
      } catch {}
    }, 120);
  });

  // --- DOM-Safe Math & Pure-SVG Mermaid ---
  const MATH_SYMS = {
    "\\alpha": "α", "\\beta": "β", "\\gamma": "γ", "\\delta": "δ", "\\theta": "θ",
    "\\lambda": "λ", "\\mu": "μ", "\\pi": "π", "\\sigma": "σ", "\\omega": "ω",
    "\\sum": "∑", "\\prod": "∏", "\\int": "∫", "\\infty": "∞", "\\pm": "±",
    "\\times": "×", "\\cdot": "·", "\\leq": "≤", "\\geq": "≥", "\\neq": "≠",
    "\\approx": "≈", "\\to": "→", "\\rightarrow": "→", "\\leftarrow": "←",
    "\\Rightarrow": "⇒", "\\sqrt": "√"
  };

  function renderMathDom(tex, isBlock) {
    const container = el(isBlock ? "div" : "span", isBlock ? "md-math-block" : "md-math-inline");
    let src = String(tex || "").trim();
    for (const [k, v] of Object.entries(MATH_SYMS)) {
      src = src.split(k).join(v);
    }
    const fracRe = /\\frac\{([^{}]+)\}\{([^{}]+)\}/g;
    let last = 0;
    let m;
    while ((m = fracRe.exec(src)) !== null) {
      if (m.index > last) container.appendChild(document.createTextNode(src.slice(last, m.index)));
      const frac = el("span", "md-frac");
      frac.appendChild(el("span", "md-frac-num", m[1]));
      frac.appendChild(el("span", "md-frac-den", m[2]));
      container.appendChild(frac);
      last = fracRe.lastIndex;
    }
    if (last < src.length) container.appendChild(document.createTextNode(src.slice(last)));
    return container;
  }

  function renderMermaidCardDom(source) {
    const tr = t();
    const card = el("div", "md-mermaid-card");
    const hdr = el("div", "md-code-hdr");
    hdr.appendChild(el("span", "", "mermaid"));
    const toggleBtn = el("button", "", tr.mermaidSource);
    toggleBtn.type = "button";
    hdr.appendChild(toggleBtn);
    card.appendChild(hdr);

    const body = el("div", "md-mermaid-body");
    const srcPre = el("pre", "hidden");
    srcPre.style.margin = "0";
    srcPre.appendChild(el("code", "", source));

    const svgEl = buildMermaidSvgDom(source);
    if (svgEl) {
      body.appendChild(svgEl);
      body.appendChild(srcPre);
      let showSrc = false;
      toggleBtn.onclick = () => {
        showSrc = !showSrc;
        svgEl.classList.toggle("hidden", showSrc);
        srcPre.classList.toggle("hidden", !showSrc);
        toggleBtn.textContent = showSrc ? tr.mermaidDiagram : tr.mermaidSource;
      };
    } else {
      srcPre.classList.remove("hidden");
      toggleBtn.classList.add("hidden");
      body.appendChild(srcPre);
    }
    card.appendChild(body);
    return card;
  }

  function buildMermaidSvgDom(source) {
    const lines = String(source || "").split("\n").map((l) => l.trim()).filter(Boolean);
    if (lines.length === 0 || !/^(flowchart|graph)\s+/i.test(lines[0])) return null;
    const nodes = new Map();
    const edges = [];
    const parseNode = (tok) => {
      const m = tok.trim().match(/^([A-Za-z0-9_]+)(?:\[([^\]]+)\]|\(([^)]+)\)|\{([^}]+)\})?$/);
      if (!m) return null;
      const id = m[1];
      const label = (m[2] || m[3] || m[4] || id).replace(/^["']|["']$/g, "");
      if (!nodes.has(id)) nodes.set(id, { id, label });
      return id;
    };
    for (let i = 1; i < lines.length; i++) {
      const m = lines[i].match(/^(.+?)\s*--+(?:\|([^|]+)\|)?-+>\s*(.+)$/);
      if (!m) continue;
      const from = parseNode(m[1]);
      const to = parseNode(m[3]);
      if (from && to) edges.push({ from, to, label: (m[2] || "").trim() });
    }
    if (nodes.size === 0 || nodes.size > 24) return null;
    const ns = "http://www.w3.org/2000/svg";
    const list = [...nodes.values()];
    const nodeW = 148, nodeH = 38, gapY = 28, pad = 16;
    const width = 280;
    const height = pad * 2 + list.length * nodeH + Math.max(0, list.length - 1) * gapY;
    const svg = document.createElementNS(ns, "svg");
    svg.setAttribute("viewBox", `0 0 ${width} ${height}`);
    svg.setAttribute("class", "md-mermaid-svg");

    const pos = new Map();
    list.forEach((n, idx) => {
      pos.set(n.id, { x: (width - nodeW) / 2, y: pad + idx * (nodeH + gapY) });
    });

    for (const e of edges) {
      const a = pos.get(e.from);
      const b = pos.get(e.to);
      if (!a || !b) continue;
      const line = document.createElementNS(ns, "line");
      line.setAttribute("x1", String(a.x + nodeW / 2));
      line.setAttribute("y1", String(a.y + nodeH));
      line.setAttribute("x2", String(b.x + nodeW / 2));
      line.setAttribute("y2", String(b.y));
      line.setAttribute("stroke", "#7aa2ff");
      line.setAttribute("stroke-width", "2");
      svg.appendChild(line);
      if (e.label) {
        const lbl = document.createElementNS(ns, "text");
        lbl.setAttribute("x", String(a.x + nodeW / 2 + 8));
        lbl.setAttribute("y", String((a.y + nodeH + b.y) / 2 + 4));
        lbl.setAttribute("fill", "#9aa0ad");
        lbl.setAttribute("font-size", "11");
        lbl.textContent = e.label;
        svg.appendChild(lbl);
      }
    }

    for (const n of list) {
      const p = pos.get(n.id);
      const rect = document.createElementNS(ns, "rect");
      rect.setAttribute("x", String(p.x));
      rect.setAttribute("y", String(p.y));
      rect.setAttribute("width", String(nodeW));
      rect.setAttribute("height", String(nodeH));
      rect.setAttribute("rx", "10");
      rect.setAttribute("fill", "#26282f");
      rect.setAttribute("stroke", "#7aa2ff");
      rect.setAttribute("stroke-width", "1.5");
      svg.appendChild(rect);

      const txt = document.createElementNS(ns, "text");
      txt.setAttribute("x", String(p.x + nodeW / 2));
      txt.setAttribute("y", String(p.y + nodeH / 2 + 4));
      txt.setAttribute("text-anchor", "middle");
      txt.setAttribute("fill", "#eceef2");
      txt.setAttribute("font-size", "12");
      txt.textContent = n.label.slice(0, 20);
      svg.appendChild(txt);
    }
    return svg;
  }

  /**
   * 100% DOM-safe inline Markdown renderer (zero innerHTML / zero eval).
   * Strictly blocks javascript:, data:, vbscript:, and raw HTML tags.
   */
  function appendInlineMd(parent, raw) {
    const str = String(raw || "");
    const tokenRe = /!\[([^\]]*)\]\(([^)]+)\)|\[([^\]]+)\]\(([^)]+)\)|`([^`]+)`|\$([^$\n]+)\$|\\\((.+?)\\\)|\*\*\*([^*]+)\*\*\*|\*\*([^*]+)\*\*|~~([^~]+)~~|\*([^*]+)\*/g;
    let lastIdx = 0;
    let match;

    while ((match = tokenRe.exec(str)) !== null) {
      if (match.index > lastIdx) {
        parent.appendChild(document.createTextNode(str.slice(lastIdx, match.index)));
      }
      if (match[1] !== undefined && match[2] !== undefined) {
        const alt = match[1];
        const src = match[2].trim();
        let resolved = "";
        if (isSafeHttpUrl(src) || isSafeRelativeMediaUrl(src)) resolved = src;
        else if (!/^[a-z][a-z0-9+.-]*:/i.test(src)) {
          resolved = `${state.baseUrl}/api/media?path=${encodeURIComponent(src)}&token=${encodeURIComponent(state.token)}`;
        }
        if (resolved) {
          const img = el("img", "md-img");
          img.src = resolved;
          img.alt = alt;
          img.loading = "lazy";
          img.onclick = () => openLightbox(resolved);
          parent.appendChild(img);
        } else {
          parent.appendChild(document.createTextNode(match[0]));
        }
      } else if (match[3] !== undefined && match[4] !== undefined) {
        const label = match[3];
        const href = match[4].trim();
        if (isSafeHttpUrl(href)) {
          const a = el("a", "", label);
          a.href = href;
          a.target = "_blank";
          a.rel = "noopener noreferrer";
          parent.appendChild(a);
        } else if (/^file:\/\//i.test(href)) {
          const chip = el("button", "md-file-chip", "📄 " + label);
          chip.type = "button";
          chip.title = href;
          chip.onclick = () => openFileChip(href);
          parent.appendChild(chip);
        } else {
          parent.appendChild(document.createTextNode(label));
        }
      } else if (match[5] !== undefined) {
        parent.appendChild(el("code", "", match[5]));
      } else if (match[6] !== undefined || match[7] !== undefined) {
        parent.appendChild(renderMathDom(match[6] || match[7], false));
      } else if (match[8] !== undefined) {
        const strong = el("strong");
        strong.appendChild(el("em", "", match[8]));
        parent.appendChild(strong);
      } else if (match[9] !== undefined) {
        parent.appendChild(el("strong", "", match[9]));
      } else if (match[10] !== undefined) {
        parent.appendChild(el("del", "", match[10]));
      } else if (match[11] !== undefined) {
        parent.appendChild(el("em", "", match[11]));
      }
      lastIdx = tokenRe.lastIndex;
    }

    if (lastIdx < str.length) {
      parent.appendChild(document.createTextNode(str.slice(lastIdx)));
    }
  }

  function renderMarkdownDom(md) {
    const tr = t();
    const frag = document.createDocumentFragment();
    const lines = String(md || "").replace(/\r\n/g, "\n").split("\n");
    let i = 0;

    while (i < lines.length) {
      const line = lines[i];

      // Block math $$...$$ or \[...\]
      if (/^\s*(\$\$|\\\[)/.test(line)) {
        const closeMarker = line.trim().startsWith("\\[") ? "\\]" : "$$";
        const firstBody = line.trim().slice(2);
        if (firstBody.endsWith(closeMarker) && firstBody.length > 2) {
          frag.appendChild(renderMathDom(firstBody.slice(0, -2), true));
          i++;
          continue;
        }
        const mathLines = firstBody ? [firstBody] : [];
        i++;
        while (i < lines.length && !lines[i].trim().endsWith(closeMarker)) {
          mathLines.push(lines[i]);
          i++;
        }
        if (i < lines.length) {
          const tail = lines[i].trim().slice(0, -closeMarker.length);
          if (tail) mathLines.push(tail);
          i++;
        }
        frag.appendChild(renderMathDom(mathLines.join(" "), true));
        continue;
      }

      // Collapsible <details><summary>...</summary>...</details> (pure text/markdown, zero HTML parsing)
      if (/^\s*<details>/i.test(line)) {
        i++;
        let summaryText = "Details";
        const bodyLines = [];
        while (i < lines.length && !/^\s*<\/details>/i.test(lines[i])) {
          const sumM = lines[i].match(/^\s*<summary>(.*?)<\/summary>\s*$/i);
          if (sumM) summaryText = sumM[1];
          else bodyLines.push(lines[i]);
          i++;
        }
        if (i < lines.length) i++;
        const det = el("details", "md-details");
        det.appendChild(el("summary", "", summaryText));
        det.appendChild(renderMarkdownDom(bodyLines.join("\n")));
        frag.appendChild(det);
        continue;
      }

      // Fenced code block (including mermaid)
      if (/^\s*(```|~~~)/.test(line)) {
        const fence = line.trim().slice(0, 3);
        const lang = line.trim().slice(3).trim();
        const codeLines = [];
        i++;
        while (i < lines.length && !lines[i].trim().startsWith(fence)) {
          codeLines.push(lines[i]);
          i++;
        }
        if (i < lines.length) i++;
        const codeText = codeLines.join("\n");
        if (lang.toLowerCase() === "mermaid") {
          frag.appendChild(renderMermaidCardDom(codeText));
          continue;
        }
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

      // Nested / Task / Unordered / Ordered Lists
      const listMatch = line.match(/^(\s*)([-*]|\d+\.)\s+(.*)$/);
      if (listMatch) {
        const isOrdered = /\d+\./.test(listMatch[2]);
        const listEl = el(isOrdered ? "ol" : "ul");
        while (i < lines.length) {
          const m = lines[i].match(/^(\s*)([-*]|\d+\.)\s+(.*)$/);
          if (!m) break;
          const indent = Math.min(3, Math.floor(m[1].length / 2));
          let txt = m[3];
          const taskM = txt.match(/^\[([ xX])\]\s+(.*)$/);
          const li = el("li");
          if (indent > 0) li.style.marginLeft = (indent * 16) + "px";
          if (taskM) {
            li.appendChild(document.createTextNode(taskM[1].toLowerCase() === "x" ? "☑ " : "☐ "));
            txt = taskM[2];
          }
          appendInlineMd(li, txt);
          listEl.appendChild(li);
          i++;
        }
        frag.appendChild(listEl);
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

  // --- Lightbox & file:/// Code Viewer ---
  function openLightbox(url) {
    const modal = $("lightbox-modal");
    const img = $("lightbox-img");
    if (!modal || !img) return;
    img.src = url;
    img.classList.remove("zoomed");
    modal.classList.remove("hidden");
  }
  if ($("btn-lightbox-zoom")) $("btn-lightbox-zoom").onclick = () => $("lightbox-img").classList.toggle("zoomed");
  if ($("btn-lightbox-close")) $("btn-lightbox-close").onclick = () => $("lightbox-modal").classList.add("hidden");

  async function openFileChip(uri) {
    const pid = $("sel-project").value;
    if (!pid) return;
    const raw = uri.replace(/^file:\/\/\/?/i, "");
    const hashSplit = raw.split("#");
    const filePath = decodeURIComponent(hashSplit[0]);
    const lineMatch = (hashSplit[1] || "").match(/^L(\d+)(?:-L?(\d+))?/i);
    const startLine = lineMatch ? parseInt(lineMatch[1], 10) : 0;
    const endLine = lineMatch && lineMatch[2] ? parseInt(lineMatch[2], 10) : startLine;

    const modal = $("file-viewer-modal");
    const body = $("file-viewer-body");
    $("file-viewer-title").textContent = filePath;
    clearEl(body);
    body.appendChild(el("div", "muted", "..."));
    modal.classList.remove("hidden");

    try {
      const data = await api(`/api/projects/${encodeURIComponent(pid)}/file?path=${encodeURIComponent(filePath)}`);
      clearEl(body);
      const lines = String(data.content || "").split("\n");
      let scrollTarget = null;
      lines.forEach((lnText, idx) => {
        const ln = idx + 1;
        const isHl = startLine > 0 && ln >= startLine && ln <= endLine;
        const row = el("div", "fv-line" + (isHl ? " hl" : ""));
        row.appendChild(el("span", "fv-ln", String(ln)));
        row.appendChild(el("span", "", lnText));
        if (isHl && !scrollTarget) scrollTarget = row;
        body.appendChild(row);
      });
      if (scrollTarget) scrollTarget.scrollIntoView({ block: "center" });
    } catch (e) {
      clearEl(body);
      body.appendChild(el("div", "error-box", e.message));
    }
  }
  if ($("btn-file-close")) $("btn-file-close").onclick = () => $("file-viewer-modal").classList.add("hidden");

  // --- Sessions & WS Chat ---
  async function createSession(projectId) {
    const model = $("sel-model").value || "";
    const mode = $("sel-mode").value || "default";
    const effort = $("sel-effort") ? ($("sel-effort").value || null) : null;
    const useWt = Boolean($("chk-worktree") && $("chk-worktree").checked);
    const carryWt = Boolean($("chk-carry-changes") && $("chk-carry-changes").checked);
    const res = await api("/api/sessions", {
      method: "POST",
      body: JSON.stringify({
        project_id: projectId,
        model,
        mode,
        provider: state.provider,
        reasoning_effort: effort,
        use_worktree: useWt || carryWt,
        carry_changes: carryWt
      }),
    });
    if ($("chk-carry-changes")) $("chk-carry-changes").checked = false;
    state.sessionId = res.session_id;
    state.worktreeBranch = res.worktree_branch || "";
    state.worktreePath = res.worktree_path || "";
    updateWorktreeUi();
    state.lastEventId = 0;
    state.activityRow = null;
    state.assistantBubble = null;
    localStorage.setItem("gr_session", state.sessionId);
    clearEl($("chat-feed"));
    connectWs(state.sessionId);
    loadConversations();
    refreshBurnForecast(state.sessionId);
  }

  async function refreshBurnForecast(sessionId) {
    const bar = $("burn-forecast-bar");
    if (!bar || !sessionId) return;
    try {
      const bf = await api("/api/sessions/" + encodeURIComponent(sessionId) + "/burn-forecast");
      if (bf && bf.is_cold) {
        const txt = state.lang === "vi" ? (bf.message_vi || bf.message_en) : (bf.message_en || bf.message_vi);
        if (txt) {
          bar.textContent = txt;
          bar.classList.remove("hidden");
          return;
        }
      }
      bar.classList.add("hidden");
    } catch {
      bar.classList.add("hidden");
    }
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
    $("chat-feed").appendChild(row);
    state.activityRow = row;
    return row;
  }

  function finalizeActivityRow() {
    const row = state.activityRow;
    if (!row) return;
    const tr = t();
    if (Array.isArray(row._editFiles) && row._editFiles.length > 0) {
      const uniqueFiles = Array.from(new Set(row._editFiles));
      row.textContent = `Edited ${uniqueFiles.length} file(s) (${uniqueFiles.slice(0, 2).join(", ")}) · ${row._steps || 0} steps`;
    } else {
      row.textContent = row._steps > 0 ? tr.doneSteps(row._steps) : tr.thoughtDone;
    }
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
        if (ev.provider && PROVIDER_META[ev.provider]) {
          state.provider = ev.provider;
          updateTopbarProviderBadge();
        }
        break;
      case "user_message":
        if (!ev.client_msg_id) appendUserBubble(ev.text || "");
        break;
      case "thought_delta": {
        const row = ensureActivityRow();
        row.textContent = "● " + tr.thinkingNow;
        scrollFeed();
        break;
      }
      case "tool_call": {
        const row = ensureActivityRow();
        row._steps = (row._steps || 0) + 1;
        const tName = String(ev.name || "").toLowerCase();
        if (ev.diff || ev.kind === "edit" || tName.includes("edit") || tName.includes("write")) {
          if (!Array.isArray(row._editFiles)) row._editFiles = [];
          for (const loc of ev.locations || []) {
            const base = String(loc).split(/[/\\]/).pop();
            if (base) row._editFiles.push(base);
          }
        }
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
          img.onclick = () => openLightbox(url);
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
      case "plan_updated":
        renderPlanCard(ev.steps || []);
        break;
      case "wrap_up_card":
        renderWrapUpCard(ev);
        break;
      case "steer_updated":
      case "queue_updated":
        if (Array.isArray(ev.steers)) state.steers = ev.steers;
        if (Array.isArray(ev.queue)) state.queuedPrompts = ev.queue;
        if (typeof ev.paused === "boolean") state.queuePaused = ev.paused;
        renderSteerQueueBar();
        break;
      case "state_reconcile":
        if (Array.isArray(ev.plan_steps) && ev.plan_steps.length > 0) renderPlanCard(ev.plan_steps);
        if (Array.isArray(ev.steers)) state.steers = ev.steers;
        if (Array.isArray(ev.queue)) state.queuedPrompts = ev.queue;
        state.queuePaused = Boolean(ev.queue_paused);
        renderSteerQueueBar();
        if (ev.effective_status) {
          setRunning(ev.effective_status === "running" || ev.effective_status === "cancelling");
        }
        break;
      case "prompt_unsent":
        if (ev.text) {
          $("prompt-input").value = ev.text;
          saveComposerDraft();
        }
        break;
      case "aside_reply":
        if (ev.aside) {
          state.asides = [...(state.asides || []), ev.aside];
          renderAsideList();
        }
        break;
      case "turn_complete": {
        setRunning(false);
        finalizeActivityRow();
        if (state.assistantBubble && state.assistantRawText) {
          attachTurnFooter(state.assistantBubble, state.assistantRawText);
        }
        state.assistantBubble = null;
        state.assistantRawText = "";
        renderSteerQueueBar();
        break;
      }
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

  let planCardExpanded = false;
  function renderPlanCard(steps) {
    const box = $("plan-card");
    if (!box) return;
    if (!Array.isArray(steps) || steps.length === 0) {
      box.classList.add("hidden");
      clearEl(box);
      return;
    }
    box.classList.remove("hidden");
    clearEl(box);
    const doneCount = steps.filter((s) => s.status === "done" || s.status === "completed").length;
    const head = el("div");
    head.style.display = "flex";
    head.style.justifyContent = "space-between";
    head.style.cursor = "pointer";
    head.appendChild(el("strong", "", `Plan: ${doneCount}/${steps.length} steps`));
    head.appendChild(el("span", "muted", planCardExpanded ? "▲" : "▼"));
    head.onclick = () => {
      planCardExpanded = !planCardExpanded;
      renderPlanCard(steps);
    };
    box.appendChild(head);
    if (planCardExpanded) {
      for (const s of steps) {
        const mark = s.status === "done" || s.status === "completed" ? "✓" : (s.status === "in_progress" ? "●" : "○");
        box.appendChild(el("div", "muted", `${mark} ${s.title || s.step || ""}`));
      }
    }
  }

  function renderWrapUpCard(ev) {
    const box = $("wrap-up-card");
    if (!box) return;
    clearEl(box);
    if (!ev || !ev.summary) {
      box.classList.add("hidden");
      return;
    }
    box.classList.remove("hidden");
    const head = el("div");
    head.style.display = "flex";
    head.style.justifyContent = "space-between";
    head.appendChild(el("strong", "", "Next Step"));
    const dis = el("button", "turn-footer-btn", "Dismiss");
    dis.type = "button";
    dis.onclick = () => box.classList.add("hidden");
    head.appendChild(dis);
    box.appendChild(head);
    box.appendChild(el("div", "", ev.summary));
    if (ev.question) box.appendChild(el("div", "muted", ev.question));
    if (Array.isArray(ev.actions) && ev.actions.length > 0) {
      const row = el("div", "row-gap-xs");
      for (const act of ev.actions.slice(0, 2)) {
        const btn = el("button", "btn btn-primary", act.label || "Run");
        btn.type = "button";
        btn.onclick = () => {
          $("prompt-input").value = act.prompt || "";
          $("composer").dispatchEvent(new Event("submit"));
          box.classList.add("hidden");
        };
        row.appendChild(btn);
      }
      box.appendChild(row);
    }
  }

  function renderSteerQueueBar() {
    const box = $("steer-queue-bar");
    if (!box) return;
    clearEl(box);
    const steers = Array.isArray(state.steers) ? state.steers : [];
    const queue = Array.isArray(state.queuedPrompts) ? state.queuedPrompts : [];
    if (!state.running && steers.length === 0 && queue.length === 0) {
      box.classList.add("hidden");
      return;
    }
    box.classList.remove("hidden");
    if (state.running) {
      const row = el("div", "row-gap-xs");
      const inp = el("input", "drawer-search");
      inp.type = "text";
      inp.placeholder = "Steer next stop...";
      inp.style.flex = "1";
      inp.style.padding = "5px 8px";
      const btn = el("button", "btn btn-secondary", "Steer");
      btn.type = "button";
      btn.onclick = async () => {
        const txt = inp.value.trim();
        if (!txt || !state.sessionId) return;
        await api(`/api/sessions/${encodeURIComponent(state.sessionId)}/steer`, {
          method: "POST",
          body: JSON.stringify({ action: "steer", text: txt, mode: "next_stop" })
        });
        inp.value = "";
      };
      row.appendChild(inp);
      row.appendChild(btn);
      box.appendChild(row);
    }
    for (const q of queue) {
      const qRow = el("div", "row-gap-xs");
      const lbl = el("span", "muted", q.text || "");
      lbl.style.flex = "1";
      const rmBtn = el("button", "turn-footer-btn", "✕");
      rmBtn.type = "button";
      rmBtn.onclick = async () => {
        if (!state.sessionId) return;
        await api(`/api/sessions/${encodeURIComponent(state.sessionId)}/steer`, {
          method: "POST",
          body: JSON.stringify({ action: "queue_remove", queue_id: q.queue_id })
        });
      };
      qRow.appendChild(lbl);
      qRow.appendChild(rmBtn);
      box.appendChild(qRow);
    }
  }

  function attachTurnFooter(bubble, fullText) {
    const footer = el("div", "turn-footer");
    const snippet = String(fullText || "").slice(0, 220);
    const asideBtn = el("button", "turn-footer-btn", "Aside");
    asideBtn.type = "button";
    asideBtn.onclick = () => openAsideModal(snippet);
    const bdBtn = el("button", "turn-footer-btn", "Break down");
    bdBtn.type = "button";
    bdBtn.onclick = async () => {
      openAsideModal(snippet);
      await submitAsideQuery("Break down step by step", true);
    };
    const forkBtn = el("button", "turn-footer-btn", "Fork");
    forkBtn.type = "button";
    forkBtn.onclick = () => openForkModal(0);
    footer.appendChild(asideBtn);
    footer.appendChild(bdBtn);
    footer.appendChild(forkBtn);
    bubble.appendChild(footer);
  }

  let activeAsideAnchor = "";
  function renderAsideList() {
    const listEl = $("aside-list");
    if (!listEl) return;
    clearEl(listEl);
    for (const a of state.asides || []) {
      const card = el("div", "card");
      card.appendChild(el("strong", "", a.question || ""));
      card.appendChild(el("div", "", a.answer || ""));
      if (a.decision_needed) {
        card.appendChild(el("div", "decision-card", a.decision_needed));
      }
      listEl.appendChild(card);
    }
  }

  async function openAsideModal(anchorSnippet) {
    activeAsideAnchor = anchorSnippet || "";
    const chip = $("aside-anchor-chip");
    if (chip) {
      chip.textContent = activeAsideAnchor;
      chip.classList.toggle("hidden", !activeAsideAnchor);
    }
    $("aside-modal").classList.remove("hidden");
    if (state.sessionId) {
      try {
        const res = await api(`/api/sessions/${encodeURIComponent(state.sessionId)}/asides`);
        state.asides = res.asides || [];
        renderAsideList();
      } catch {}
    }
  }

  async function submitAsideQuery(question, breakDown) {
    if (!state.sessionId || !question) return;
    const simpleMode = $("chk-aside-simple") ? $("chk-aside-simple").checked : true;
    const res = await api(`/api/sessions/${encodeURIComponent(state.sessionId)}/aside`, {
      method: "POST",
      body: JSON.stringify({
        anchor_snippet: activeAsideAnchor,
        question,
        simple_mode: simpleMode,
        break_down: Boolean(breakDown)
      })
    });
    if (res && res.aside) {
      state.asides = [...(state.asides || []), res.aside];
      renderAsideList();
    }
  }

  if ($("btn-aside-close")) $("btn-aside-close").onclick = () => $("aside-modal").classList.add("hidden");
  if ($("btn-aside-send")) {
    $("btn-aside-send").onclick = async () => {
      const q = ($("aside-input").value || "").trim();
      if (!q) return;
      $("aside-input").value = "";
      await submitAsideQuery(q, false);
    };
  }
  if ($("btn-aside-breakdown")) {
    $("btn-aside-breakdown").onclick = async () => {
      const q = ($("aside-input").value || "").trim() || "Break down step by step";
      $("aside-input").value = "";
      await submitAsideQuery(q, true);
    };
  }

  function openForkModal(turnIndex) {
    const container = $("fork-engine-buttons");
    if (!container) return;
    clearEl(container);
    for (const eng of [
      { id: "antigravity", label: "Antigravity" },
      { id: "claude_code", label: "Claude Code" },
      { id: "codex", label: "Codex" }
    ]) {
      const b = el("button", "btn btn-secondary full", `Fork to ${eng.label}`);
      b.type = "button";
      b.onclick = async () => {
        if (!state.sessionId) return;
        const forked = await api(`/api/sessions/${encodeURIComponent(state.sessionId)}/fork`, {
          method: "POST",
          body: JSON.stringify({ turn_index: turnIndex, target_provider: eng.id })
        });
        $("fork-modal").classList.add("hidden");
        if (forked && forked.session_id) {
          state.sessionId = forked.session_id;
          connectWs(forked.session_id);
        }
      };
      container.appendChild(b);
    }
    $("fork-modal").classList.remove("hidden");
  }
  if ($("btn-fork-cancel")) $("btn-fork-cancel").onclick = () => $("fork-modal").classList.add("hidden");

  if ($("chat-feed")) {
    $("chat-feed").addEventListener("scroll", () => {
      const feed = $("chat-feed");
      const sticky = $("turn-sticky");
      if (!sticky) return;
      const nearBottom = (feed.scrollHeight - feed.scrollTop - feed.clientHeight) < 80;
      const lastUser = feed.querySelectorAll(".msg.user");
      const txt = lastUser.length > 0 ? lastUser[lastUser.length - 1].textContent : "";
      if (!nearBottom && txt) {
        sticky.textContent = txt;
        sticky.classList.remove("hidden");
      } else {
        sticky.classList.add("hidden");
      }
    });
    if ($("turn-sticky")) {
      $("turn-sticky").onclick = () => scrollFeed();
    }
  }

  $("prompt-input").addEventListener("input", saveComposerDraft);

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
      saveComposerDraft();
      setRunning(true);
      state.ws.send(JSON.stringify({ type: "prompt", text, client_msg_id: cid }));
    } catch (err) {
      setRunning(false);
      handleEvent({ type: "error", message: err.message || "Error" });
    }
  });

  // --- Inline Web Speech API (Voice-to-Prompt EC-79) ---
  function stopVoiceRecognition() {
    state.voiceListening = false;
    if ($("voice-bar")) $("voice-bar").classList.add("hidden");
    if ($("mic-btn")) $("mic-btn").classList.remove("recording");
    if (state.voiceRec) {
      try { state.voiceRec.stop(); } catch {}
    }
  }

  function startVoiceRecognition() {
    const SR = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SR) {
      handleEvent({ type: "error", message: t().voiceUnsupported });
      return;
    }
    const rec = new SR();
    state.voiceRec = rec;
    state.voiceBaseDraft = ($("prompt-input").value || "").trimEnd();
    const loc = state.voiceLocale || (state.lang === "vi" ? "vi-VN" : "en-US");
    rec.lang = loc;
    rec.interimResults = true;
    rec.continuous = true;
    rec.onstart = () => {
      state.voiceListening = true;
      if ($("voice-bar")) $("voice-bar").classList.remove("hidden");
      if ($("mic-btn")) $("mic-btn").classList.add("recording");
      if ($("btn-voice-lang")) $("btn-voice-lang").textContent = loc.startsWith("vi") ? "VI" : "EN";
    };
    rec.onresult = (ev) => {
      let finals = "";
      let interim = "";
      for (let i = 0; i < ev.results.length; i++) {
        const chunk = ev.results[i][0] ? ev.results[i][0].transcript : "";
        if (ev.results[i].isFinal) finals += " " + chunk;
        else interim += " " + chunk;
      }
      const spoken = (finals + interim).trim();
      const base = state.voiceBaseDraft;
      $("prompt-input").value = base ? (spoken ? base + " " + spoken : base) : spoken;
      saveComposerDraft();
    };
    rec.onerror = () => stopVoiceRecognition();
    rec.onend = () => stopVoiceRecognition();
    rec.start();
  }

  if ($("mic-btn")) {
    $("mic-btn").onclick = () => {
      if (state.voiceListening) stopVoiceRecognition();
      else startVoiceRecognition();
    };
  }
  if ($("btn-voice-stop")) $("btn-voice-stop").onclick = stopVoiceRecognition;
  if ($("btn-voice-lang")) {
    $("btn-voice-lang").onclick = () => {
      const cur = state.voiceLocale || (state.lang === "vi" ? "vi-VN" : "en-US");
      state.voiceLocale = cur.startsWith("vi") ? "en-US" : "vi-VN";
      $("btn-voice-lang").textContent = state.voiceLocale.startsWith("vi") ? "VI" : "EN";
      if (state.voiceListening) {
        stopVoiceRecognition();
        startVoiceRecognition();
      }
    };
  }

  $("stop-btn").addEventListener("click", () => {
    if (state.ws && state.ws.readyState === WebSocket.OPEN) {
      state.ws.send(JSON.stringify({ type: "cancel" }));
    }
  });

  // --- Diff & Git Actions ---
  function setGitMsg(msg, isErr = false) {
    const box = $("git-status-msg");
    if (!box) return;
    if (!msg) {
      box.classList.add("hidden");
      return;
    }
    box.textContent = msg;
    box.style.color = isErr ? "var(--err)" : "var(--ok)";
    box.classList.remove("hidden");
  }

  async function loadDiff() {
    const pid = $("sel-project").value;
    if (!pid && !state.worktreeBranch) return;
    updateWorktreeUi();
    const btn = $("btn-refresh-diff");
    setBtnSpin(btn, true);
    try {
      const diffUrl = (state.sessionId && state.worktreeBranch)
        ? `/api/sessions/${encodeURIComponent(state.sessionId)}/diff`
        : `/api/projects/${encodeURIComponent(pid)}/diff`;
      const [data, br] = await Promise.all([
        api(diffUrl),
        pid ? api(`/api/projects/${encodeURIComponent(pid)}/git/branches`).catch(() => ({ branches: [], current: "" })) : Promise.resolve({ branches: [], current: "" })
      ]);
      const selBr = $("sel-branch");
      if (selBr) {
        clearEl(selBr);
        const branches = br.branches || (data.branch ? [data.branch] : []);
        for (const b of branches) {
          const opt = document.createElement("option");
          opt.value = b;
          opt.textContent = b;
          if (b === (br.current || data.branch)) opt.selected = true;
          selBr.appendChild(opt);
        }
      }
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

  if ($("sel-branch")) {
    $("sel-branch").addEventListener("change", async () => {
      const pid = $("sel-project").value;
      const branch = $("sel-branch").value;
      if (!pid || !branch) return;
      try {
        await api(`/api/projects/${encodeURIComponent(pid)}/git/checkout`, {
          method: "POST",
          body: JSON.stringify({ branch })
        });
        setGitMsg("Checked out " + branch);
        loadDiff();
      } catch (e) {
        setGitMsg(e.message, true);
      }
    });
  }
  if ($("btn-git-stage")) {
    $("btn-git-stage").onclick = async () => {
      const pid = $("sel-project").value;
      if (!pid) return;
      try {
        const res = await api(`/api/projects/${encodeURIComponent(pid)}/git/stage`, {
          method: "POST",
          body: JSON.stringify({ paths: ["."] })
        });
        setGitMsg(res.message || "Staged");
        loadDiff();
      } catch (e) { setGitMsg(e.message, true); }
    };
  }
  if ($("btn-git-suggest")) {
    $("btn-git-suggest").onclick = async () => {
      const pid = $("sel-project").value;
      if (!pid) return;
      try {
        const res = await api(`/api/projects/${encodeURIComponent(pid)}/git/suggest-commit`, { method: "POST", body: "{}" });
        if (res.message) $("git-commit-msg").value = res.message;
      } catch (e) { setGitMsg(e.message, true); }
    };
  }
  if ($("btn-git-commit")) {
    $("btn-git-commit").onclick = async () => {
      const pid = $("sel-project").value;
      const message = $("git-commit-msg").value.trim();
      if (!pid || !message) return;
      try {
        const res = await api(`/api/projects/${encodeURIComponent(pid)}/git/commit`, {
          method: "POST",
          body: JSON.stringify({ message })
        });
        $("git-commit-msg").value = "";
        setGitMsg(res.message || "Committed");
        loadDiff();
      } catch (e) { setGitMsg(e.message, true); }
    };
  }
  if ($("btn-git-pull")) {
    $("btn-git-pull").onclick = async () => {
      const pid = $("sel-project").value;
      if (!pid) return;
      try {
        const res = await api(`/api/projects/${encodeURIComponent(pid)}/git/pull`, { method: "POST", body: "{}" });
        setGitMsg(res.message || "Pulled");
        loadDiff();
      } catch (e) { setGitMsg(e.message, true); }
    };
  }
  if ($("btn-git-push")) {
    $("btn-git-push").onclick = async () => {
      const pid = $("sel-project").value;
      if (!pid) return;
      try {
        const res = await api(`/api/projects/${encodeURIComponent(pid)}/git/push`, { method: "POST", body: "{}" });
        setGitMsg(res.message || "Pushed");
        if ($("push-recovery-bar")) $("push-recovery-bar").classList.add("hidden");
      } catch (e) {
        setGitMsg(e.message, true);
        renderPushRecoveryBar(pid, e.message || "");
      }
    };
  }

  function renderPushRecoveryBar(pid, errMsg) {
    const bar = $("push-recovery-bar");
    if (!bar) return;
    clearEl(bar);
    bar.classList.remove("hidden");
    bar.appendChild(el("div", "", `Push Recovery: ${errMsg}`));
    const row = el("div", "row-gap-xs");
    for (const item of [
      { action: "pull_and_push", label: "Pull & Push" },
      { action: "switch_https", label: "Switch HTTPS" },
      { action: "open_draft_pr", label: "Open Draft PR" }
    ]) {
      const btn = el("button", "btn btn-secondary", item.label);
      btn.type = "button";
      btn.onclick = async () => {
        const r = await api(`/api/projects/${encodeURIComponent(pid)}/git/push-recover`, {
          method: "POST",
          body: JSON.stringify({ action: item.action })
        });
        setGitMsg(r.output || item.action, !r.ok);
        if (r.ok) bar.classList.add("hidden");
      };
      row.appendChild(btn);
    }
    bar.appendChild(row);
  }

  if ($("btn-git-hunks")) {
    $("btn-git-hunks").onclick = async () => {
      const pid = $("sel-project").value;
      const panel = $("hunks-panel");
      if (!pid || !panel) return;
      if (!panel.classList.contains("hidden")) {
        panel.classList.add("hidden");
        return;
      }
      const resp = await api(`/api/projects/${encodeURIComponent(pid)}/git/hunks`);
      const hunks = resp.hunks || [];
      clearEl(panel);
      panel.classList.remove("hidden");
      panel.appendChild(el("strong", "", `Scratch GIT_INDEX_FILE Partial Hunks (${hunks.length})`));
      const selected = new Set(hunks.map((h) => h.hunk_id));
      for (const h of hunks.slice(0, 10)) {
        const row = el("label", "row-gap-xs");
        const cb = document.createElement("input");
        cb.type = "checkbox";
        cb.checked = true;
        cb.onchange = () => {
          if (cb.checked) selected.add(h.hunk_id);
          else selected.delete(h.hunk_id);
        };
        row.appendChild(cb);
        row.appendChild(el("span", "mono", `${h.file} ${h.header}`));
        panel.appendChild(row);
      }
      const cBtn = el("button", "btn btn-primary", "Partial Commit");
      cBtn.type = "button";
      cBtn.onclick = async () => {
        const message = ($("git-commit-msg").value || "").trim() || "chore: partial hunk commit";
        try {
          const r = await api(`/api/projects/${encodeURIComponent(pid)}/git/partial-commit`, {
            method: "POST",
            body: JSON.stringify({ hunk_ids: Array.from(selected), message })
          });
          setGitMsg(r.message || "Partial committed");
          panel.classList.add("hidden");
          loadDiff();
        } catch (err) {
          setGitMsg(err.message, true);
        }
      };
      panel.appendChild(cBtn);
    };
  }

  if ($("btn-review-start")) {
    $("btn-review-start").onclick = async () => {
      const pid = $("sel-project").value;
      const bar = $("review-findings-bar");
      if (!pid || !bar) return;
      const res = await api(`/api/projects/${encodeURIComponent(pid)}/review/start`, {
        method: "POST",
        body: JSON.stringify({ session_id: state.sessionId || null })
      });
      const rev = res.review || {};
      const findings = rev.findings || [];
      clearEl(bar);
      bar.classList.remove("hidden");
      bar.appendChild(el("strong", "", `Findings (${findings.length}) · ${rev.summary || ""}`));
      if (rev.branch === "main" || rev.branch === "master") {
        bar.appendChild(el("div", "decision-card", `Branch-Safety Guard: active branch is protected '${rev.branch}'.`));
      }
      for (const f of findings.slice(0, 5)) {
        const fCard = el("div", "card");
        fCard.appendChild(el("strong", "", `[${(f.severity || "med").toUpperCase()}] ${f.title || ""}`));
        if (f.description) fCard.appendChild(el("div", "muted", f.description));
        const fixBtn = el("button", "btn btn-secondary", "Fix");
        fixBtn.type = "button";
        fixBtn.onclick = () => {
          fixBtn.textContent = "Fixing…";
          $("prompt-input").value = `Fix finding '${f.title}' in ${f.file}:${f.line_start}. ${f.suggested_fix || ""}`;
          showPanel("chat");
        };
        fCard.appendChild(fixBtn);
        bar.appendChild(fCard);
      }
    };
  }

  if ($("btn-open-timeline")) {
    $("btn-open-timeline").onclick = async () => {
      const pid = $("sel-project").value;
      const modal = $("timeline-modal");
      const listEl = $("timeline-list");
      if (!pid || !modal || !listEl) return;
      const res = await api(`/api/projects/${encodeURIComponent(pid)}/timeline`);
      clearEl(listEl);
      for (const item of res.entries || []) {
        const card = el("div", "card");
        card.appendChild(el("strong", "", `T#${item.turn_index + 1} · ${item.summary}`));
        if (item.gloss) card.appendChild(el("div", "muted", item.gloss));
        const row = el("div", "row-gap-xs");
        for (const tier of [1, 2]) {
          const btn = el("button", "btn btn-secondary", tier === 1 ? "Rewind Tier 1" : "Rewind Tier 2");
          btn.type = "button";
          btn.onclick = async () => {
            const sid = state.sessionId || "manual_rewind";
            try {
              const r = await api(`/api/sessions/${encodeURIComponent(sid)}/rewind/execute`, {
                method: "POST",
                body: JSON.stringify({ entry_id: item.entry_id, tier, project_id: pid })
              });
              setGitMsg(r.message || "Rewound");
              modal.classList.add("hidden");
              loadDiff();
            } catch (err) {
              setGitMsg(err.message, true);
            }
          };
          row.appendChild(btn);
        }
        card.appendChild(row);
        listEl.appendChild(card);
      }
      modal.classList.remove("hidden");
    };
  }
  if ($("btn-timeline-close")) $("btn-timeline-close").onclick = () => $("timeline-modal").classList.add("hidden");

  // --- PWA Worktree Actions (EC-78) ---
  function openWorktreeModal(title, lines, confirmEnabled, onConfirm) {
    const modal = $("worktree-modal");
    const body = $("wt-modal-body");
    if (!modal || !body) return;
    $("wt-modal-title").textContent = title;
    clearEl(body);
    for (const ln of lines) {
      body.appendChild(el("div", "", ln));
    }
    const okBtn = $("btn-wt-modal-confirm");
    okBtn.disabled = !confirmEnabled;
    okBtn.onclick = async () => {
      await onConfirm();
      modal.classList.add("hidden");
    };
    $("btn-wt-modal-cancel").onclick = () => modal.classList.add("hidden");
    modal.classList.remove("hidden");
  }

  if ($("btn-wt-carry")) {
    $("btn-wt-carry").onclick = async () => {
      if (!state.sessionId) return;
      try {
        const res = await api(`/api/sessions/${encodeURIComponent(state.sessionId)}/worktree/carry`, { method: "POST", body: "{}" });
        state.sessionId = res.session_id;
        state.worktreeBranch = res.worktree_branch || "";
        state.worktreePath = res.worktree_path || "";
        localStorage.setItem("gr_session", state.sessionId);
        updateWorktreeUi();
        setGitMsg("Moved to worktree " + state.worktreeBranch);
        connectWs(state.sessionId);
        loadConversations().catch(() => {});
        loadDiff();
      } catch (e) { setGitMsg(e.message, true); }
    };
  }

  if ($("btn-wt-merge")) {
    $("btn-wt-merge").onclick = async () => {
      if (!state.sessionId) return;
      try {
        const dry = await api(`/api/sessions/${encodeURIComponent(state.sessionId)}/worktree/merge`, {
          method: "POST",
          body: JSON.stringify({ dry_run: true, confirm: false })
        });
        const lines = dry.has_conflicts
          ? [dry.message, ...(dry.conflict_files || []).map((f) => "• CONFLICT: " + f)]
          : [dry.message, ...(dry.commit_subjects || []).slice(0, 6).map((s) => "• " + s)];
        openWorktreeModal("Merge Worktree (Dry-Run)", lines, !dry.has_conflicts, async () => {
          const merged = await api(`/api/sessions/${encodeURIComponent(state.sessionId)}/worktree/merge`, {
            method: "POST",
            body: JSON.stringify({ dry_run: false, confirm: true })
          });
          setGitMsg(merged.message || "Merged", Boolean(merged.has_conflicts));
          loadDiff();
        });
      } catch (e) { setGitMsg(e.message, true); }
    };
  }

  if ($("btn-wt-delete")) {
    $("btn-wt-delete").onclick = async () => {
      if (!state.sessionId) return;
      try {
        const facts = await api(`/api/sessions/${encodeURIComponent(state.sessionId)}/worktree/facts`);
        const lines = [
          `Branch: ${facts.branch}`,
          `Uncommitted: ${facts.uncommitted_files} | Untracked: ${facts.untracked_files}`,
          `Branch-only commits: ${facts.branch_only_commits} | Active sessions: ${facts.active_sessions}`
        ];
        if (facts.stale_warning_gt_7d) lines.push(`Warning: worktree age is ${facts.age_days} days (> 7 days).`);
        openWorktreeModal("Delete Git Worktree", lines, true, async () => {
          const rm = await api(`/api/sessions/${encodeURIComponent(state.sessionId)}/worktree`, { method: "DELETE" });
          state.worktreeBranch = "";
          state.worktreePath = "";
          updateWorktreeUi();
          setGitMsg(rm.message || "Worktree updated");
          loadConversations().catch(() => {});
        });
      } catch (e) { setGitMsg(e.message, true); }
    };
  }

  // --- Multi-Provider Quota ---
  function renderQuotaGroupCard(container, title, groups, rawText) {
    if (!groups || groups.length === 0) {
      if (rawText) container.appendChild(el("pre", "card", `${title}\n${rawText}`));
      return;
    }
    for (const g of groups) {
      const card = el("div", "card");
      card.appendChild(el("strong", "", title ? `${title} · ${g.name || ""}` : (g.name || "")));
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
  }

  async function loadUsage() {
    const btn = $("btn-refresh-usage");
    setBtnSpin(btn, true);
    try {
      const [data, insights] = await Promise.all([
        api("/api/usage?provider=all"),
        api("/api/stats/insights").catch(() => null),
      ]);
      const container = $("usage-cards");
      clearEl(container);

      const nearAlerts = Array.isArray(data.near_limit) ? data.near_limit : [];
      if (nearAlerts.length > 0) {
        const alertCard = el("div", "triage-alert-card");
        alertCard.appendChild(el("div", "", state.lang === "vi" ? "Cảnh báo Near-Limit Triage" : "Near-Limit Triage"));
        for (const a of nearAlerts) {
          alertCard.appendChild(el("div", "muted", a.message || (a.provider + " " + a.bucket)));
        }
        try {
          const sessResp = await api("/api/sessions");
          const running = (sessResp.sessions || []).filter((s) => s.status === "running" || s.status === "cancelling");
          for (const rs of running) {
            const row = el("div", "row-gap-xs");
            row.appendChild(el("span", "muted", rs.title || rs.id));
            const stopBtn = el("button", "btn btn-deny", state.lang === "vi" ? "Dừng" : "Stop");
            stopBtn.type = "button";
            stopBtn.addEventListener("click", async () => {
              await api("/api/sessions/" + encodeURIComponent(rs.id) + "/triage-stop", { method: "POST", body: "{}" });
              await loadUsage();
            });
            row.appendChild(stopBtn);
            alertCard.appendChild(row);
          }
        } catch {}
        container.appendChild(alertCard);
      }

      const engineBuckets = Array.isArray(data.buckets) ? data.buckets : [];
      if (engineBuckets.length > 0) {
        const bCard = el("div", "card");
        bCard.appendChild(el("div", "card-title", state.lang === "vi" ? "Headroom 3 CLI Engines" : "3-CLI Engine Headroom"));
        for (const b of engineBuckets) {
          const pct = Math.max(0, Math.min(100, Math.round(b.remaining_pct || 0)));
          bCard.appendChild(el("div", "muted", b.provider + " · " + b.bucket + " (" + b.plan_tier + "): " + pct + "%"));
        }
        container.appendChild(bCard);
      }

      if (insights) {
        const iCard = el("div", "card");
        iCard.appendChild(el("div", "card-title", "Warm / Cold Cost Insights"));
        const summaryTxt = "Warm: $" + (insights.warm_usd || 0).toFixed(3) +
          " · Cold: $" + (insights.cold_usd || 0).toFixed(3) +
          " · Out: $" + (insights.output_usd || 0).toFixed(3) +
          " · Cache: " + Math.round(insights.cache_hit_pct || 0) + "%";
        iCard.appendChild(el("div", "mono", summaryTxt));
        if (Array.isArray(insights.hourly_heatmap) && insights.hourly_heatmap.length > 0) {
          const maxH = Math.max(1, ...insights.hourly_heatmap);
          const hm = el("div", "insights-heatmap");
          for (const c of insights.hourly_heatmap.slice(0, 24)) {
            const bar = el("div", "insights-bar");
            bar.style.height = Math.round(4 + (c / maxH) * 22) + "px";
            if (!c) bar.style.opacity = "0.25";
            hm.appendChild(bar);
          }
          iCard.appendChild(hm);
        }
        container.appendChild(iCard);
      }

      const byProv = data.by_provider || {};
      const keys = Object.keys(byProv);
      if (keys.length > 0) {
        for (const k of keys) {
          const entry = byProv[k] || {};
          const pm = providerMeta(k);
          renderQuotaGroupCard(container, pm.label, entry.parsed?.groups || [], entry.raw_text || "");
        }
      } else {
        renderQuotaGroupCard(container, "", data.parsed?.groups || [], data.raw_text || "");
      }
      if (container.childNodes.length === 0) {
        container.appendChild(el("pre", "card", t().noUsage));
      }
    } finally {
      setBtnSpin(btn, false);
    }
  }

  // --- Remote Task Terminal ANSI ---
  function appendAnsiText(container, text) {
    const ansiRe = /\x1b\[([0-9;]*)m/g;
    let last = 0;
    let cls = "";
    let m;
    const mapCls = (codes) => {
      const parts = codes.split(";").map(Number);
      if (parts.includes(0)) return "";
      let next = cls;
      for (const c of parts) {
        if (c === 1) next += " ansi-bold";
        else if (c === 31 || c === 91) next = "ansi-red";
        else if (c === 32 || c === 92) next = "ansi-green";
        else if (c === 33 || c === 93) next = "ansi-yellow";
        else if (c === 34 || c === 94) next = "ansi-blue";
        else if (c === 35 || c === 95) next = "ansi-magenta";
        else if (c === 36 || c === 96) next = "ansi-cyan";
      }
      return next.trim();
    };
    while ((m = ansiRe.exec(text)) !== null) {
      if (m.index > last) {
        const chunk = text.slice(last, m.index);
        container.appendChild(cls ? el("span", cls, chunk) : document.createTextNode(chunk));
      }
      cls = mapCls(m[1]);
      last = ansiRe.lastIndex;
    }
    if (last < text.length) {
      const chunk = text.slice(last);
      container.appendChild(cls ? el("span", cls, chunk) : document.createTextNode(chunk));
    }
    container.scrollTop = container.scrollHeight;
  }

  async function loadTasks() {
    const pid = $("sel-project").value;
    if (!pid) return;
    const sel = $("sel-task");
    clearEl(sel);
    try {
      const data = await api(`/api/projects/${encodeURIComponent(pid)}/tasks`);
      const tasks = data.tasks || [];
      if (tasks.length === 0) {
        sel.appendChild(el("option", "", t().noTasks));
      } else {
        for (const tk of tasks) {
          const opt = document.createElement("option");
          opt.value = tk.id;
          opt.textContent = `${tk.label} (${tk.command})`;
          sel.appendChild(opt);
        }
      }
    } catch {}
    loadSmartRunContract(pid).catch(() => {});
    loadProjectTerminals(pid).catch(() => {});
  }

  async function loadSmartRunContract(pid) {
    const listEl = $("smart-run-list");
    if (!listEl) return;
    try {
      const contract = await api(`/api/projects/${encodeURIComponent(pid)}/smart-run/contract`);
      clearEl(listEl);
      for (const st of (contract.steps || []).slice(0, 8)) {
        const card = el("div", "smart-run-card");
        const top = el("div", "row-gap-xs");
        top.style.justifyContent = "space-between";
        const kindBadge = st.kind === "service" ? "SERVICE" : "TASK";
        top.appendChild(el("strong", "", `[${kindBadge}] ${st.label}`));
        const runBtn = el("button", "btn btn-primary", "Chạy");
        runBtn.type = "button";
        runBtn.onclick = () => startSmartRunStep(pid, st.id);
        top.appendChild(runBtn);
        card.appendChild(top);
        card.appendChild(el("span", "mono muted", st.command));
        if (st.risk_tags && st.risk_tags.length > 0) {
          card.appendChild(el("span", "decision-card", `Risk: ${st.risk_tags.join(", ")}`));
        }
        listEl.appendChild(card);
      }
    } catch {}
  }

  async function startSmartRunStep(pid, stepId) {
    const out = $("term-output");
    clearEl($("smart-run-banner"));
    $("smart-run-banner").classList.add("hidden");
    clearEl($("smart-run-stdin-bar"));
    $("smart-run-stdin-bar").classList.add("hidden");
    clearEl($("smart-run-diag"));
    $("smart-run-diag").classList.add("hidden");
    try {
      const res = await api(`/api/projects/${encodeURIComponent(pid)}/smart-run/start`, {
        method: "POST",
        body: JSON.stringify({ step_id: stepId })
      });
      const run = res.run;
      if (!run) return;
      state.activeSmartRunId = run.run_id;
      appendAnsiText(out, `\x1b[36m[Smart Run ${run.step_id}] ${run.command}\x1b[0m\n`);
      if (state.smartRunWs) { try { state.smartRunWs.close(); } catch {} }
      const ticket = await requestWsTicket();
      const wsBase = state.baseUrl.replace(/^http/i, "ws");
      const url = ticket
        ? `${wsBase}/ws/smart-run/runs/${encodeURIComponent(run.run_id)}?ticket=${encodeURIComponent(ticket)}`
        : `${wsBase}/ws/smart-run/runs/${encodeURIComponent(run.run_id)}`;
      const ws = new WebSocket(url);
      state.smartRunWs = ws;
      ws.onopen = () => {
        if (!ticket) ws.send(JSON.stringify({ type: "auth", token: state.token }));
      };
      ws.onmessage = (ev) => {
        try {
          const msg = JSON.parse(ev.data);
          if (msg.type === "chunk" && msg.data) appendAnsiText(out, msg.data);
          if (msg.type === "ready" && msg.service_url) {
            const ban = $("smart-run-banner");
            clearEl(ban);
            ban.appendChild(el("span", "", `Service ready: ${msg.service_url}`));
            const row = el("div", "row-gap-xs");
            if (isSafeHttpUrl(msg.service_url)) {
              const link = document.createElement("a");
              link.href = msg.service_url;
              link.target = "_blank";
              link.rel = "noopener noreferrer";
              link.className = "btn btn-secondary";
              link.textContent = "Mở";
              row.appendChild(link);
            }
            const restBtn = el("button", "btn btn-secondary", "Restart");
            restBtn.type = "button";
            restBtn.onclick = () => api(`/api/smart-run/runs/${encodeURIComponent(run.run_id)}/restart`, { method: "POST", body: "{}" });
            const stopBtn = el("button", "btn btn-deny", "Stop");
            stopBtn.type = "button";
            stopBtn.onclick = () => api(`/api/smart-run/runs/${encodeURIComponent(run.run_id)}/stop`, { method: "POST", body: "{}" });
            row.appendChild(restBtn);
            row.appendChild(stopBtn);
            ban.appendChild(row);
            ban.classList.remove("hidden");
          }
          if (msg.type === "stdin_prompt" && msg.prompt) {
            const sbar = $("smart-run-stdin-bar");
            clearEl(sbar);
            sbar.appendChild(el("span", "", msg.prompt.prompt_line || "Stdin:"));
            for (const opt of msg.prompt.quick_replies || []) {
              const qb = el("button", "btn btn-primary", opt.label);
              qb.type = "button";
              qb.onclick = async () => {
                await api(`/api/smart-run/runs/${encodeURIComponent(run.run_id)}/stdin`, {
                  method: "POST",
                  body: JSON.stringify({ input: opt.input })
                });
                sbar.classList.add("hidden");
              };
              sbar.appendChild(qb);
            }
            sbar.classList.remove("hidden");
          }
          if (msg.type === "diagnosis" && msg.diagnosis) {
            const diagEl = $("smart-run-diag");
            clearEl(diagEl);
            diagEl.appendChild(el("strong", "", msg.diagnosis.summary));
            diagEl.appendChild(el("div", "muted", `${msg.diagnosis.likely_cause} · ${msg.diagnosis.suggested_fix}`));
            const sendBtn = el("button", "btn btn-secondary", "Đưa lỗi vào Chat");
            sendBtn.type = "button";
            sendBtn.onclick = () => {
              $("prompt-input").value = msg.diagnosis.chat_prompt_draft || msg.diagnosis.summary;
              showPanel("chat");
              $("prompt-input").focus();
            };
            diagEl.appendChild(sendBtn);
            diagEl.classList.remove("hidden");
          }
        } catch {}
      };
    } catch (e) {
      appendAnsiText(out, `\x1b[31m${e.message}\x1b[0m\n`);
    }
  }

  async function loadProjectTerminals(pid) {
    const tabs = $("ps-term-tabs");
    if (!tabs) return;
    try {
      const data = await api(`/api/projects/${encodeURIComponent(pid)}/terminals`);
      clearEl(tabs);
      for (const tm of data.terminals || []) {
        const b = el("button", "btn btn-secondary", `${tm.title} (${tm.prompt_state})`);
        b.type = "button";
        b.onclick = () => connectPsTerminal(tm.id);
        tabs.appendChild(b);
      }
    } catch {}
  }

  async function connectPsTerminal(tid) {
    state.activeTerminalId = tid;
    const out = $("term-output");
    if (state.psTermWs) { try { state.psTermWs.close(); } catch {} }
    const ticket = await requestWsTicket();
    const wsBase = state.baseUrl.replace(/^http/i, "ws");
    const url = ticket
      ? `${wsBase}/ws/terminals/${encodeURIComponent(tid)}?ticket=${encodeURIComponent(ticket)}`
      : `${wsBase}/ws/terminals/${encodeURIComponent(tid)}`;
    const ws = new WebSocket(url);
    state.psTermWs = ws;
    ws.onopen = () => {
      if (!ticket) ws.send(JSON.stringify({ type: "auth", token: state.token }));
    };
    ws.onmessage = (ev) => {
      try {
        const msg = JSON.parse(ev.data);
        if (msg.type === "snapshot") {
          clearEl(out);
          if (msg.output) appendAnsiText(out, msg.output);
          if ($("ps-term-status") && msg.terminal) {
            $("ps-term-status").textContent = `PS OSC 133 · ${msg.terminal.prompt_state}`;
          }
        } else if (msg.type === "output") {
          const txt = msg.clean_data || msg.data || "";
          if (txt) appendAnsiText(out, txt);
          if (ws.readyState === WebSocket.OPEN) {
            ws.send(JSON.stringify({ type: "ack", chars: (msg.data || "").length, seq: msg.seq }));
          }
        } else if (msg.type === "osc133" && $("ps-term-status")) {
          const ecTxt = msg.exit_code !== undefined ? ` · exit=${msg.exit_code}` : "";
          $("ps-term-status").textContent = `PS OSC 133 (${msg.phase}) · ${msg.prompt_state}${ecTxt}`;
        }
      } catch {}
    };
  }

  if ($("btn-open-ps-term")) {
    $("btn-open-ps-term").onclick = async () => {
      const pid = $("sel-project").value;
      if (!pid) return;
      try {
        const res = await api(`/api/projects/${encodeURIComponent(pid)}/terminals`, {
          method: "POST",
          body: JSON.stringify({})
        });
        await loadProjectTerminals(pid);
        if (res.terminal && res.terminal.id) connectPsTerminal(res.terminal.id);
      } catch {}
    };
  }

  if ($("btn-send-ps-cmd")) {
    $("btn-send-ps-cmd").onclick = async () => {
      const inp = $("ps-term-input");
      const cmd = (inp && inp.value ? inp.value : "").trim();
      if (!cmd || !state.activeTerminalId) return;
      await api(`/api/terminals/${encodeURIComponent(state.activeTerminalId)}/input`, {
        method: "POST",
        body: JSON.stringify({ command: cmd })
      });
      inp.value = "";
    };
  }

  // --- Schedules & EngineHolds Modal ---
  async function loadSchedulesModal() {
    const modal = $("schedules-modal");
    const listEl = $("schedules-list");
    const holdsEl = $("schedules-holds-banner");
    if (!modal || !listEl) return;
    try {
      const data = await api("/api/schedules");
      if (holdsEl) {
        clearEl(holdsEl);
        const holds = data.holds || [];
        if (holds.length > 0) {
          holdsEl.textContent = "Engine Holds: " + holds.map((h) => `${h.provider} (${h.reason})`).join(", ");
          holdsEl.classList.remove("hidden");
        } else {
          holdsEl.classList.add("hidden");
        }
      }
      clearEl(listEl);
      for (const s of data.schedules || []) {
        const card = el("div", "smart-run-card");
        const top = el("div", "row-gap-xs");
        top.style.justifyContent = "space-between";
        top.appendChild(el("strong", "", `${s.name} · [${s.enabled ? "ON" : "OFF"}]`));
        const actions = el("div", "row-gap-xs");
        const runBtn = el("button", "btn btn-secondary", "Run");
        runBtn.type = "button";
        runBtn.onclick = async () => { await api(`/api/schedules/${encodeURIComponent(s.id)}/run-now`, { method: "POST", body: "{}" }); loadSchedulesModal(); };
        const togBtn = el("button", "btn btn-secondary", s.enabled ? "Tắt" : "Bật");
        togBtn.type = "button";
        togBtn.onclick = async () => { await api(`/api/schedules/${encodeURIComponent(s.id)}`, { method: "PATCH", body: JSON.stringify({ enabled: !s.enabled }) }); loadSchedulesModal(); };
        const delBtn = el("button", "btn btn-deny", "Xóa");
        delBtn.type = "button";
        delBtn.onclick = async () => { await api(`/api/schedules/${encodeURIComponent(s.id)}`, { method: "DELETE" }); loadSchedulesModal(); };
        actions.appendChild(runBtn); actions.appendChild(togBtn); actions.appendChild(delBtn);
        top.appendChild(actions);
        card.appendChild(top);
        card.appendChild(el("div", "muted", s.prompt));
        if (s.last_error) card.appendChild(el("div", "decision-card", s.last_error));
        listEl.appendChild(card);
      }
      modal.classList.remove("hidden");
    } catch {}
  }

  if ($("btn-open-schedules")) $("btn-open-schedules").onclick = loadSchedulesModal;
  if ($("btn-schedules-close")) $("btn-schedules-close").onclick = () => $("schedules-modal").classList.add("hidden");
  if ($("btn-sched-create")) {
    $("btn-sched-create").onclick = async () => {
      const pid = $("sel-project").value;
      const name = $("sched-name").value.trim() || "Scheduled Task";
      const kind = $("sched-kind").value;
      const expr = $("sched-expr").value.trim() || "15";
      const prompt = $("sched-prompt").value.trim();
      const useWt = !!($("sched-wt") && $("sched-wt").checked);
      if (!pid || !prompt) return;
      const body = kind === "cron"
        ? { name, project_id: pid, prompt, trigger_kind: "cron", expression: expr, use_worktree: useWt }
        : { name, project_id: pid, prompt, trigger_kind: "every", minutes: parseInt(expr, 10) || 15, use_worktree: useWt };
      await api("/api/schedules", { method: "POST", body: JSON.stringify(body) });
      $("sched-prompt").value = "";
      loadSchedulesModal();
    };
  }

  // --- Local Provider Proxy Modal ---
  if ($("btn-open-proxy")) {
    $("btn-open-proxy").onclick = async () => {
      const modal = $("proxy-modal");
      if (!modal) return;
      try {
        const res = await api("/api/provider-proxy");
        const p = res.proxy || {};
        $("chk-proxy-enabled").checked = !!p.enabled;
        $("proxy-upstream-url").value = p.upstream_url || "http://127.0.0.1:11434/v1";
        $("proxy-model-override").value = p.model_override || "";
        $("proxy-api-key").value = "";
        $("proxy-status-msg").textContent = p.has_api_key ? `API key đã lưu (${p.masked_api_key || "***"})` : "Chưa có API key";
      } catch {}
      modal.classList.remove("hidden");
    };
  }
  if ($("btn-proxy-close")) $("btn-proxy-close").onclick = () => $("proxy-modal").classList.add("hidden");
  if ($("btn-proxy-save")) {
    $("btn-proxy-save").onclick = async () => {
      try {
        const body = {
          enabled: !!$("chk-proxy-enabled").checked,
          upstream_url: $("proxy-upstream-url").value.trim(),
          model_override: $("proxy-model-override").value.trim() || null,
          allow_insecure_http_remote: false
        };
        const rawKey = $("proxy-api-key").value.trim();
        if (rawKey) body.api_key = rawKey;
        const res = await api("/api/provider-proxy", { method: "POST", body: JSON.stringify(body) });
        const p = res.proxy || {};
        $("proxy-status-msg").textContent = `Đã lưu · ${p.enabled ? ("Đang bật @ " + (p.listening_url || "127.0.0.1")) : "Đã tắt"}`;
        $("proxy-api-key").value = "";
      } catch (e) {
        $("proxy-status-msg").textContent = e.message || "Lỗi cấu hình Proxy";
      }
    };
  }

  if ($("btn-term-clear")) $("btn-term-clear").onclick = () => clearEl($("term-output"));
  if ($("btn-stop-task")) {
    $("btn-stop-task").onclick = () => {
      if (state.taskWs && state.taskWs.readyState === WebSocket.OPEN) {
        state.taskWs.send(JSON.stringify({ type: "cancel" }));
      }
    };
  }
  if ($("btn-run-task")) {
    $("btn-run-task").onclick = async () => {
      const pid = $("sel-project").value;
      const taskId = $("sel-task").value;
      if (!pid || !taskId) return;
      if (state.taskWs) { try { state.taskWs.close(); } catch {} }
      const out = $("term-output");
      appendAnsiText(out, `\x1b[36m$ ${taskId}\x1b[0m\n`);
      $("btn-stop-task").classList.remove("hidden");
      const ticket = await requestWsTicket();
      const wsBase = state.baseUrl.replace(/^http/i, "ws");
      const url = ticket
        ? `${wsBase}/ws/projects/${encodeURIComponent(pid)}/tasks/stream?ticket=${encodeURIComponent(ticket)}&task_id=${encodeURIComponent(taskId)}`
        : `${wsBase}/ws/projects/${encodeURIComponent(pid)}/tasks/stream?task_id=${encodeURIComponent(taskId)}`;
      const ws = new WebSocket(url);
      state.taskWs = ws;
      ws.onopen = () => {
        if (!ticket) ws.send(JSON.stringify({ type: "auth", token: state.token }));
      };
      ws.onmessage = (ev) => {
        try {
          const msg = JSON.parse(ev.data);
          if (msg.type === "task_output" && msg.chunk) appendAnsiText(out, msg.chunk);
          if (msg.type === "task_finished") {
            appendAnsiText(out, `\n\x1b[${msg.success ? "32" : "31"}m[exit ${msg.exit_code}]\x1b[0m\n`);
            $("btn-stop-task").classList.add("hidden");
          }
        } catch {}
      };
      ws.onclose = () => $("btn-stop-task").classList.add("hidden");
    };
  }

  // --- Web Push (RFC 8291 VAPID) ---
  function b64urlToUint8Array(b64url) {
    const pad = "=".repeat((4 - (b64url.length % 4)) % 4);
    const b64 = (b64url + pad).replace(/-/g, "+").replace(/_/g, "/");
    const bin = atob(b64);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }

  function arrayBufToB64url(buf) {
    const bytes = new Uint8Array(buf);
    let bin = "";
    for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
    return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
  }

  if ($("btn-web-push")) {
    $("btn-web-push").onclick = async () => {
      if (!("serviceWorker" in navigator) || !("PushManager" in window)) return;
      const btn = $("btn-web-push");
      setBtnSpin(btn, true);
      try {
        if (state.pushSubId) {
          await api(`/api/push/subscriptions/${encodeURIComponent(state.pushSubId)}`, { method: "DELETE" });
          state.pushSubId = "";
          localStorage.removeItem("gr_push_sub_id");
          updatePwaControlButtons();
          return;
        }
        const perm = await Notification.requestPermission();
        if (perm !== "granted") return;
        const reg = await navigator.serviceWorker.ready;
        const vapid = await api("/api/push/vapid-public-key");
        const sub = await reg.pushManager.subscribe({
          userVisibleOnly: true,
          applicationServerKey: b64urlToUint8Array(vapid.public_key)
        });
        const p256dh = arrayBufToB64url(sub.getKey("p256dh"));
        const auth = arrayBufToB64url(sub.getKey("auth"));
        const saved = await api("/api/push/subscriptions", {
          method: "POST",
          body: JSON.stringify({
            channel: "web_push",
            endpoint: sub.endpoint,
            p256dh,
            auth,
            device_name: "PWA Safari/Chrome"
          })
        });
        state.pushSubId = saved.subscription?.id || "active";
        localStorage.setItem("gr_push_sub_id", state.pushSubId);
        updatePwaControlButtons();
      } finally {
        setBtnSpin(btn, false);
      }
    };
  }

  // --- WebAuthn Face ID / Touch ID Lock ---
  function showLockOverlay() {
    if (!state.webAuthnCredId || !state.token) return;
    state.locked = true;
    $("lock-error").classList.add("hidden");
    $("lock-overlay").classList.remove("hidden");
  }

  async function triggerWebAuthnUnlock() {
    if (!window.PublicKeyCredential || !state.webAuthnCredId) return;
    try {
      const challenge = new Uint8Array(32);
      crypto.getRandomValues(challenge);
      await navigator.credentials.get({
        publicKey: {
          challenge,
          allowCredentials: [{ type: "public-key", id: b64urlToUint8Array(state.webAuthnCredId) }],
          userVerification: "required",
          timeout: 60000
        }
      });
      state.locked = false;
      $("lock-overlay").classList.add("hidden");
    } catch (e) {
      $("lock-error").textContent = e.message || "Biometric check failed";
      $("lock-error").classList.remove("hidden");
    }
  }

  if ($("btn-unlock-biometric")) $("btn-unlock-biometric").onclick = triggerWebAuthnUnlock;

  if ($("btn-webauthn-lock")) {
    $("btn-webauthn-lock").onclick = async () => {
      if (!window.PublicKeyCredential) return;
      if (state.webAuthnCredId) {
        state.webAuthnCredId = "";
        localStorage.removeItem("gr_webauthn_cred");
        updatePwaControlButtons();
        return;
      }
      try {
        const challenge = new Uint8Array(32);
        const userId = new Uint8Array(16);
        crypto.getRandomValues(challenge);
        crypto.getRandomValues(userId);
        const cred = await navigator.credentials.create({
          publicKey: {
            challenge,
            rp: { name: "Gravity Remote" },
            user: { id: userId, name: "gravity-user", displayName: "Gravity Remote User" },
            pubKeyCredParams: [{ type: "public-key", alg: -7 }],
            authenticatorSelection: { authenticatorAttachment: "platform", userVerification: "required" },
            timeout: 60000
          }
        });
        if (cred && cred.rawId) {
          state.webAuthnCredId = arrayBufToB64url(cred.rawId);
          localStorage.setItem("gr_webauthn_cred", state.webAuthnCredId);
          updatePwaControlButtons();
        }
      } catch (e) {
        handleEvent({ type: "error", message: e.message || "WebAuthn unavailable" });
      }
    };
  }

  document.addEventListener("visibilitychange", () => {
    if (document.hidden) {
      state.lastHiddenAt = Date.now();
    } else if (state.webAuthnCredId && state.lastHiddenAt > 0 && (Date.now() - state.lastHiddenAt) > 120000) {
      showLockOverlay();
    }
  });

  // --- Service Worker Registration & Notification Deep-Link ---
  if ("serviceWorker" in navigator) {
    navigator.serviceWorker.register("/sw.js").catch(() => {});
    navigator.serviceWorker.addEventListener("message", (ev) => {
      const msg = ev.data;
      if (msg && msg.type === "gravity_deeplink" && msg.sessionId) {
        if (msg.provider && PROVIDER_META[msg.provider]) setActiveProvider(msg.provider);
        state.sessionId = msg.sessionId;
        localStorage.setItem("gr_session", state.sessionId);
        showPanel("chat");
        connectWs(state.sessionId);
      }
    });
  }

  $("btn-refresh-diff").addEventListener("click", loadDiff);
  $("btn-refresh-usage").addEventListener("click", loadUsage);

  applyLang();
  restoreComposerDraft();
  updateWorktreeUi();
  let magicPairParts = null;
  if (window.location.hash && window.location.hash.startsWith("#pair=")) {
    const frag = window.location.hash.slice("#pair=".length).trim();
    try {
      window.history.replaceState(null, "", window.location.pathname + window.location.search);
    } catch {}
    const dot = frag.indexOf(".");
    if (dot > 0 && dot < frag.length - 1) {
      magicPairParts = [frag.slice(0, dot), frag.slice(dot + 1)];
    }
  }
  if (magicPairParts) {
    runPwaMagicLink(magicPairParts[0], magicPairParts[1]);
  } else if (state.token) {
    showMainScreen().catch(() => showPairScreen(""));
  } else {
    showPairScreen("");
  }
})();
