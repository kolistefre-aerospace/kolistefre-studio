(function () {
  "use strict";

  const KEYS = {
    theme: "kolistefre_theme",
    providers: "kolistefre_providers",
    activeProvider: "kolistefre_active_provider",
    history: "kolistefre_history",
    agentRuns: "kolistefre_agent_runs",
    studioFiles: "kolistefre_studio_files",
    settings: "kolistefre_settings"
  };

  const DEFAULT_SETTINGS = { temperature: 0.4, maxTokens: 2048, topP: 0.95 };

  const state = {
    providers: loadJson(KEYS.providers, []),
    activeProviderId: localStorage.getItem(KEYS.activeProvider) || "",
    settings: loadJson(KEYS.settings, { ...DEFAULT_SETTINGS }),
    messages: [],
    attachment: null,
    history: loadJson(KEYS.history, []),
    agentRuns: loadJson(KEYS.agentRuns, []),
    studioFiles: loadJson(KEYS.studioFiles, clone(window.KOLISTEFRE_TEMPLATES.dashboard)),
    activeFile: "index.html",
    sessionId: "sess_" + Date.now()
  };

  const $ = (id) => document.getElementById(id);

  function loadJson(key, fallback) {
    try {
      const raw = localStorage.getItem(key);
      return raw ? JSON.parse(raw) : fallback;
    } catch (_) {
      return fallback;
    }
  }

  function saveJson(key, value) {
    try {
      localStorage.setItem(key, JSON.stringify(value));
    } catch (_) {}
  }

  function clone(obj) {
    return JSON.parse(JSON.stringify(obj));
  }

  function toast(msg) {
    const el = $("toast");
    el.textContent = msg;
    el.classList.add("show");
    clearTimeout(toast._t);
    toast._t = setTimeout(() => el.classList.remove("show"), 2600);
  }

  // Theme
  const savedTheme = localStorage.getItem(KEYS.theme);
  if (savedTheme === "light" || savedTheme === "dark") {
    document.documentElement.setAttribute("data-theme", savedTheme);
  }
  $("themeToggle").addEventListener("click", () => {
    const next = document.documentElement.getAttribute("data-theme") === "dark" ? "light" : "dark";
    document.documentElement.setAttribute("data-theme", next);
    localStorage.setItem(KEYS.theme, next);
  });

  // Navigation & Responsive Drawers
  const workspace = document.querySelector(".workspace");
  const sidebar = $("sidebar");
  const inspector = $("inspector");

  document.querySelectorAll(".nav-item").forEach((btn) => {
    btn.addEventListener("click", () => {
      switchView(btn.dataset.view);
      sidebar.classList.remove("open");
    });
  });

  function switchView(name) {
    document.querySelectorAll(".nav-item").forEach((b) => b.classList.toggle("active", b.dataset.view === name));
    document.querySelectorAll(".view").forEach((v) => v.classList.toggle("active", v.id === "view-" + name));
    if (name === "history") renderHistory();
    if (name === "models") renderProviders();
    if (name === "training") renderTrainingScript();
    if (name === "agent") renderAgentRuns();
  }

  $("menuToggle").addEventListener("click", () => sidebar.classList.toggle("open"));
  $("settingsToggle").addEventListener("click", () => {
    if (window.innerWidth <= 1024) {
      inspector.classList.toggle("open");
    } else {
      workspace.classList.toggle("inspector-hidden");
    }
  });
  $("closeInspectorBtn").addEventListener("click", () => inspector.classList.remove("open"));

  // Run Settings
  function applySettingsUI() {
    $("tempSlider").value = state.settings.temperature;
    $("tempValue").textContent = String(state.settings.temperature);
    $("maxTokensSlider").value = state.settings.maxTokens;
    $("maxTokensValue").textContent = String(state.settings.maxTokens);
    $("topPSlider").value = state.settings.topP;
    $("topPValue").textContent = String(state.settings.topP);
  }

  ["tempSlider", "maxTokensSlider", "topPSlider"].forEach((id) => {
    $(id).addEventListener("input", () => {
      state.settings.temperature = parseFloat($("tempSlider").value);
      state.settings.maxTokens = parseInt($("maxTokensSlider").value, 10);
      state.settings.topP = parseFloat($("topPSlider").value);
      applySettingsUI();
      saveJson(KEYS.settings, state.settings);
    });
  });

  $("resetSettingsBtn").addEventListener("click", () => {
    state.settings = { ...DEFAULT_SETTINGS };
    saveJson(KEYS.settings, state.settings);
    applySettingsUI();
    toast("Settings reset");
  });

  // Providers
  function getActiveProvider() {
    return state.providers.find((p) => p.id === state.activeProviderId) || null;
  }

  function updateConnectionBadge() {
    const prov = getActiveProvider();
    const badge = $("connectionBadge");
    const text = $("connectionText");
    if (prov) {
      badge.classList.add("connected");
      text.textContent = prov.model;
    } else {
      badge.classList.remove("connected");
      text.textContent = "No endpoint";
    }
  }

  function renderProviderSelectors() {
    const sel = $("activeProviderSelect");
    sel.innerHTML = "";
    if (!state.providers.length) {
      const opt = document.createElement("option");
      opt.value = "";
      opt.textContent = "No endpoint configured";
      sel.appendChild(opt);
    } else {
      state.providers.forEach((p) => {
        const opt = document.createElement("option");
        opt.value = p.id;
        opt.textContent = `${p.name} · ${p.model}`;
        if (p.id === state.activeProviderId) opt.selected = true;
        sel.appendChild(opt);
      });
    }
    updateConnectionBadge();
  }

  $("activeProviderSelect").addEventListener("change", (e) => {
    state.activeProviderId = e.target.value;
    localStorage.setItem(KEYS.activeProvider, state.activeProviderId);
    updateConnectionBadge();
    renderProviders();
  });

  $("addProviderBtn").addEventListener("click", () => {
    const name = $("provName").value.trim();
    const type = $("provType").value;
    const baseUrl = $("provUrl").value.trim().replace(/\/+$/, "");
    const model = $("provModel").value.trim();
    const apiKey = $("provKey").value.trim();
    if (!name || !baseUrl || !model) {
      toast("Enter display name, base URL, and model ID");
      return;
    }
    const prov = { id: "prov_" + Date.now(), name, type, baseUrl, model, apiKey };
    state.providers.push(prov);
    state.activeProviderId = prov.id;
    saveJson(KEYS.providers, state.providers);
    localStorage.setItem(KEYS.activeProvider, prov.id);
    $("provName").value = "";
    $("provUrl").value = "";
    $("provModel").value = "";
    $("provKey").value = "";
    renderProviderSelectors();
    renderProviders();
    toast("Endpoint added & selected");
  });

  function renderProviders() {
    const container = $("providersList");
    container.innerHTML = "";
    if (!state.providers.length) {
      const empty = document.createElement("p");
      empty.className = "hint-note";
      empty.textContent = "No endpoints registered yet. Add an Ollama server or OpenAI-compatible HTTPS endpoint above to run live prompts.";
      container.appendChild(empty);
      return;
    }
    state.providers.forEach((p) => {
      const card = document.createElement("div");
      card.className = "provider-card" + (p.id === state.activeProviderId ? " active" : "");

      const title = document.createElement("strong");
      title.textContent = p.name;
      const meta = document.createElement("div");
      meta.className = "subtext";
      meta.textContent = `${p.type.toUpperCase()} · ${p.model}`;
      const url = document.createElement("code");
      url.style.fontSize = "11.5px";
      url.textContent = p.baseUrl;

      const actions = document.createElement("div");
      actions.className = "header-actions";
      const selectBtn = document.createElement("button");
      selectBtn.className = "btn btn-sm " + (p.id === state.activeProviderId ? "btn-primary" : "btn-secondary");
      selectBtn.textContent = p.id === state.activeProviderId ? "Active" : "Select";
      selectBtn.onclick = () => {
        state.activeProviderId = p.id;
        localStorage.setItem(KEYS.activeProvider, p.id);
        renderProviderSelectors();
        renderProviders();
      };
      const delBtn = document.createElement("button");
      delBtn.className = "btn btn-ghost btn-sm";
      delBtn.textContent = "Delete";
      delBtn.onclick = () => {
        state.providers = state.providers.filter((x) => x.id !== p.id);
        if (state.activeProviderId === p.id) {
          state.activeProviderId = state.providers[0]?.id || "";
          localStorage.setItem(KEYS.activeProvider, state.activeProviderId);
        }
        saveJson(KEYS.providers, state.providers);
        renderProviderSelectors();
        renderProviders();
      };
      actions.append(selectBtn, delBtn);
      card.append(title, meta, url, actions);
      container.appendChild(card);
    });
  }

  $("probeActiveBtn").addEventListener("click", async () => {
    const prov = getActiveProvider();
    const out = $("probeStatus");
    if (!prov) {
      out.textContent = "No endpoint selected. Add one in the Models tab first.";
      return;
    }
    const probeUrl = prov.type === "ollama" ? `${prov.baseUrl}/api/tags` : `${prov.baseUrl}/models`;
    const headers = {};
    if (prov.apiKey) headers["Authorization"] = `Bearer ${prov.apiKey}`;
    out.textContent = "Testing connection…";
    const start = performance.now();
    try {
      const res = await fetch(probeUrl, { headers });
      const ms = Math.round(performance.now() - start);
      out.textContent = res.ok ? `Connected · HTTP ${res.status} (${ms} ms)` : `HTTP ${res.status} (${ms} ms)`;
    } catch (err) {
      out.textContent = `Connection failed: ${err.message} (check HTTPS & CORS settings)`;
    }
  });

  // Chat / Create Prompt
  $("promptInput").addEventListener("input", updateCounters);
  $("promptInput").addEventListener("keydown", (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key === "Enter") {
      e.preventDefault();
      runPrompt();
    }
  });

  document.querySelectorAll(".starter-card").forEach((btn) => {
    btn.addEventListener("click", () => {
      $("promptInput").value = btn.dataset.prompt || "";
      updateCounters();
      $("promptInput").focus();
    });
  });

  $("fileAttachInput").addEventListener("change", (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      state.attachment = { name: file.name, content: String(reader.result || "").slice(0, 16000) };
      $("attachmentName").textContent = file.name;
      $("attachmentChip").classList.remove("hidden");
    };
    reader.readAsText(file);
    e.target.value = "";
  });

  $("removeAttachmentBtn").addEventListener("click", () => {
    state.attachment = null;
    $("attachmentChip").classList.add("hidden");
  });

  function updateCounters() {
    $("charCount").textContent = String($("promptInput").value.length);
    $("msgCount").textContent = String(state.messages.length);
  }

  function renderMessages() {
    const feed = $("chatMessages");
    feed.innerHTML = "";
    if (!state.messages.length) {
      const empty = $("chatEmptyState");
      if (empty) feed.appendChild(empty);
      updateCounters();
      return;
    }
    state.messages.forEach((m) => {
      const card = document.createElement("div");
      card.className = "msg-card " + (m.role === "user" ? "user" : m.role === "error" ? "error" : "assistant");
      const role = document.createElement("div");
      role.className = "msg-role";
      role.textContent = m.role === "user" ? "You" : m.role === "error" ? "Endpoint Error" : (m.model || "Model");
      const body = document.createElement("div");
      body.className = "msg-body";
      renderSafeTextWithCodeBlocks(body, m.content);
      card.append(role, body);
      feed.appendChild(card);
    });
    feed.scrollTop = feed.scrollHeight;
    updateCounters();
  }

  function renderSafeTextWithCodeBlocks(container, text) {
    const parts = String(text).split(/```/);
    parts.forEach((part, idx) => {
      if (idx % 2 === 1) {
        const pre = document.createElement("pre");
        const code = document.createElement("code");
        const newlineIdx = part.indexOf("\n");
        code.textContent = newlineIdx >= 0 ? part.slice(newlineIdx + 1) : part;
        pre.appendChild(code);
        container.appendChild(pre);
      } else if (part.trim()) {
        const span = document.createElement("span");
        span.textContent = part;
        container.appendChild(span);
      }
    });
  }

  const emptyStateNode = $("chatEmptyState");

  function restoreEmptyState() {
    const feed = $("chatMessages");
    feed.innerHTML = "";
    feed.appendChild(emptyStateNode);
    updateCounters();
  }

  async function runPrompt() {
    const input = $("promptInput");
    const rawText = input.value.trim();
    if (!rawText) return;

    const fullText = state.attachment
      ? `${rawText}\n\n[Attached file: ${state.attachment.name}]\n\`\`\`\n${state.attachment.content}\n\`\`\``
      : rawText;

    state.messages.push({ role: "user", content: rawText });
    if ($("sessionTitle").textContent === "Untitled prompt") {
      $("sessionTitle").textContent = rawText.slice(0, 42);
    }
    input.value = "";
    state.attachment = null;
    $("attachmentChip").classList.add("hidden");
    renderMessages();

    const prov = getActiveProvider();
    if (!prov) {
      state.messages.push({
        role: "error",
        content: "No live AI endpoint is connected yet. Open the Models tab to register an Ollama server or OpenAI-compatible HTTPS API, then run this prompt again."
      });
      renderMessages();
      return;
    }

    const sys = $("systemPromptInput").value.trim();
    const apiMessages = [];
    if (sys) apiMessages.push({ role: "system", content: sys });
    state.messages.forEach((m, idx) => {
      if (m.role === "user" || m.role === "assistant") {
        apiMessages.push({
          role: m.role,
          content: idx === state.messages.length - 1 ? fullText : m.content
        });
      }
    });

    const runBtn = $("runBtn");
    runBtn.disabled = true;
    runBtn.textContent = "Running…";

    try {
      let reply = "";
      const headers = { "Content-Type": "application/json" };
      if (prov.apiKey) headers["Authorization"] = `Bearer ${prov.apiKey}`;

      if (prov.type === "ollama") {
        const res = await fetch(`${prov.baseUrl}/api/chat`, {
          method: "POST",
          headers,
          body: JSON.stringify({
            model: prov.model,
            stream: false,
            messages: apiMessages,
            options: { temperature: state.settings.temperature, top_p: state.settings.topP, num_predict: state.settings.maxTokens }
          })
        });
        if (!res.ok) throw new Error(`HTTP ${res.status}: ${await res.text()}`);
        const data = await res.json();
        reply = data.message?.content || "(Empty response)";
      } else {
        const res = await fetch(`${prov.baseUrl}/chat/completions`, {
          method: "POST",
          headers,
          body: JSON.stringify({
            model: prov.model,
            messages: apiMessages,
            temperature: state.settings.temperature,
            top_p: state.settings.topP,
            max_tokens: state.settings.maxTokens
          })
        });
        if (!res.ok) throw new Error(`HTTP ${res.status}: ${await res.text()}`);
        const data = await res.json();
        reply = data.choices?.[0]?.message?.content || "(Empty response)";
      }

      state.messages.push({ role: "assistant", content: reply, model: prov.model });
      renderMessages();
      autoSaveSession();
    } catch (err) {
      state.messages.push({ role: "error", content: `Request failed: ${err.message}. Check endpoint URL, API key, HTTPS, and CORS headers.` });
      renderMessages();
    } finally {
      runBtn.disabled = false;
      runBtn.textContent = "Run";
    }
  }

  $("runBtn").addEventListener("click", runPrompt);

  $("clearChatBtn").addEventListener("click", () => {
    state.messages = [];
    $("sessionTitle").textContent = "Untitled prompt";
    restoreEmptyState();
  });

  $("newSessionBtn").addEventListener("click", () => {
    state.sessionId = "sess_" + Date.now();
    state.messages = [];
    $("sessionTitle").textContent = "Untitled prompt";
    switchView("prompt");
    restoreEmptyState();
    toast("New session started");
  });

  function autoSaveSession() {
    if (!state.messages.length) return;
    const item = {
      id: state.sessionId,
      title: $("sessionTitle").textContent,
      systemPrompt: $("systemPromptInput").value,
      messages: state.messages,
      updatedAt: new Date().toISOString()
    };
    const idx = state.history.findIndex((h) => h.id === state.sessionId);
    if (idx >= 0) state.history[idx] = item;
    else state.history.unshift(item);
    saveJson(KEYS.history, state.history.slice(0, 40));
  }

  $("savePromptBtn").addEventListener("click", () => {
    autoSaveSession();
    toast("Session saved locally");
  });

  function renderHistory() {
    const list = $("historyList");
    list.innerHTML = "";
    if (!state.history.length) {
      const p = document.createElement("p");
      p.className = "hint-note";
      p.textContent = "No saved sessions yet.";
      list.appendChild(p);
      return;
    }
    state.history.forEach((h) => {
      const card = document.createElement("div");
      card.className = "run-card";
      const title = document.createElement("strong");
      title.textContent = h.title;
      const meta = document.createElement("div");
      meta.className = "subtext";
      meta.textContent = `${h.messages.length} messages · ${new Date(h.updatedAt).toLocaleString()}`;
      const row = document.createElement("div");
      row.className = "header-actions";
      const openBtn = document.createElement("button");
      openBtn.className = "btn btn-secondary btn-sm";
      openBtn.textContent = "Open";
      openBtn.onclick = () => {
        state.sessionId = h.id;
        state.messages = clone(h.messages);
        $("sessionTitle").textContent = h.title;
        $("systemPromptInput").value = h.systemPrompt || "";
        switchView("prompt");
        renderMessages();
      };
      const delBtn = document.createElement("button");
      delBtn.className = "btn btn-ghost btn-sm";
      delBtn.textContent = "Delete";
      delBtn.onclick = () => {
        state.history = state.history.filter((x) => x.id !== h.id);
        saveJson(KEYS.history, state.history);
        renderHistory();
      };
      row.append(openBtn, delBtn);
      card.append(title, meta, row);
      list.appendChild(card);
    });
  }

  // Code Studio
  function renderFiles() {
    const list = $("fileList");
    list.innerHTML = "";
    Object.keys(state.studioFiles).forEach((name) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "file-item" + (name === state.activeFile ? " active" : "");
      btn.textContent = name;
      btn.onclick = () => {
        state.activeFile = name;
        $("activeFileName").textContent = name;
        $("codeEditor").value = state.studioFiles[name] || "";
        renderFiles();
      };
      list.appendChild(btn);
    });
    $("activeFileName").textContent = state.activeFile;
    $("codeEditor").value = state.studioFiles[state.activeFile] || "";
  }

  $("codeEditor").addEventListener("input", () => {
    state.studioFiles[state.activeFile] = $("codeEditor").value;
    saveJson(KEYS.studioFiles, state.studioFiles);
  });

  $("templateSelect").addEventListener("change", (e) => {
    const tpl = window.KOLISTEFRE_TEMPLATES[e.target.value];
    if (!tpl) return;
    state.studioFiles = clone(tpl);
    state.activeFile = Object.keys(state.studioFiles)[0];
    saveJson(KEYS.studioFiles, state.studioFiles);
    renderFiles();
    runPreview();
    toast("Template loaded");
  });

  $("addFileBtn").addEventListener("click", () => {
    const name = prompt("New filename (e.g. utils.js or page.html):");
    if (!name) return;
    const clean = name.trim();
    if (!clean) return;
    if (!(clean in state.studioFiles)) {
      state.studioFiles[clean] = "";
    }
    state.activeFile = clean;
    saveJson(KEYS.studioFiles, state.studioFiles);
    renderFiles();
  });

  $("downloadFileBtn").addEventListener("click", () => {
    downloadBlob(state.activeFile, state.studioFiles[state.activeFile] || "", "text/plain");
  });

  function logConsole(level, text) {
    const box = $("consoleOutput");
    const line = document.createElement("div");
    line.className = "console-line " + (level === "error" ? "error" : level === "warn" ? "warn" : "");
    line.textContent = `[${level}] ${text}`;
    box.appendChild(line);
    box.scrollTop = box.scrollHeight;
  }

  $("clearConsoleBtn").addEventListener("click", () => {
    $("consoleOutput").innerHTML = "";
  });

  window.addEventListener("message", (event) => {
    if (event.data && event.data.__kolistefreConsole) {
      logConsole(event.data.level || "log", event.data.text || "");
    }
  });

  function runPreview() {
    $("consoleOutput").innerHTML = "";
    let html = state.studioFiles["index.html"] || "<body><p>Add an index.html file to preview.</p></body>";
    const css = state.studioFiles["styles.css"] || "";
    const js = state.studioFiles["app.js"] || "";

    const consoleBridge = `<script>
(function(){
  const send = (level, args) => parent.postMessage({ __kolistefreConsole: true, level, text: Array.from(args).map(a => { try { return typeof a === 'object' ? JSON.stringify(a) : String(a); } catch(e) { return String(a); } }).join(' ') }, '*');
  ['log','warn','error'].forEach(k => { const orig = console[k]; console[k] = function(){ send(k, arguments); orig && orig.apply(console, arguments); }; });
  window.addEventListener('error', e => send('error', [e.message]));
})();
<\/script>`;

    html = html
      .replace(/<link[^>]*href=["']styles\.css["'][^>]*>/i, `<style>${css}</style>`)
      .replace(/<script[^>]*src=["']app\.js["'][^>]*><\/script>/i, `<script>${js}<\/script>`);
    if (html.includes("</head>")) {
      html = html.replace("</head>", consoleBridge + "</head>");
    } else {
      html = consoleBridge + html;
    }
    $("previewFrame").srcdoc = html;
    logConsole("log", "Preview rendered in sandbox");
  }

  $("runPreviewBtn").addEventListener("click", runPreview);

  // Agent Planner
  $("createAgentRunBtn").addEventListener("click", () => {
    const goal = $("agentGoalInput").value.trim();
    const errLog = $("agentErrorInput").value.trim();
    if (!goal) {
      toast("Enter a goal for the agent planner");
      return;
    }
    const steps = errLog
      ? [
          { phase: "PLAN", text: `Analyze failure for: ${goal}` },
          { phase: "DEBUG", text: `Inspect stack trace (${errLog.slice(0, 80)}${errLog.length > 80 ? "…" : ""})` },
          { phase: "EXECUTE", text: "Apply minimal targeted fix in Code Studio or backend repo" },
          { phase: "OBSERVE", text: "Check live preview console or test output" },
          { phase: "VERIFY", text: "Confirm original error no longer reproduces" },
          { phase: "COMPLETE", text: "Document root cause and commit fix" }
        ]
      : [
          { phase: "PLAN", text: `Break down architecture for: ${goal}` },
          { phase: "EXECUTE", text: "Create or update project files in Code Studio" },
          { phase: "OBSERVE", text: "Review console logs and edge cases" },
          { phase: "DEBUG", text: "Resolve layout, syntax, or runtime issues" },
          { phase: "VERIFY", text: "Run checks and verify responsive behavior" },
          { phase: "COMPLETE", text: "Push verified changes to GitHub" }
        ];

    state.agentRuns.unshift({
      id: "run_" + Date.now(),
      goal,
      hasError: Boolean(errLog),
      steps: steps.map((s) => ({ ...s, done: false })),
      createdAt: new Date().toISOString()
    });
    saveJson(KEYS.agentRuns, state.agentRuns);
    $("agentGoalInput").value = "";
    $("agentErrorInput").value = "";
    renderAgentRuns();
    toast("Agent plan saved");
  });

  function renderAgentRuns() {
    const container = $("agentRunsList");
    container.innerHTML = "";
    if (!state.agentRuns.length) {
      const p = document.createElement("p");
      p.className = "hint-note";
      p.textContent = "Create a plan above to track tasks through PLAN → EXECUTE → OBSERVE → DEBUG → VERIFY → COMPLETE.";
      container.appendChild(p);
      return;
    }
    state.agentRuns.forEach((run) => {
      const card = document.createElement("div");
      card.className = "run-card";
      const header = document.createElement("div");
      header.style.display = "flex";
      header.style.justifyContent = "space-between";
      const title = document.createElement("strong");
      title.textContent = run.goal;
      const del = document.createElement("button");
      del.className = "btn btn-ghost btn-xs";
      del.textContent = "Remove";
      del.onclick = () => {
        state.agentRuns = state.agentRuns.filter((x) => x.id !== run.id);
        saveJson(KEYS.agentRuns, state.agentRuns);
        renderAgentRuns();
      };
      header.append(title, del);

      const ul = document.createElement("ul");
      ul.className = "checklist";
      run.steps.forEach((s) => {
        const li = document.createElement("li");
        const cb = document.createElement("input");
        cb.type = "checkbox";
        cb.checked = Boolean(s.done);
        cb.onchange = () => {
          s.done = cb.checked;
          saveJson(KEYS.agentRuns, state.agentRuns);
          renderAgentRuns();
        };
        const badge = document.createElement("span");
        badge.className = "step-tag " + (s.done ? "done" : s.phase === "DEBUG" ? "debug" : "");
        badge.textContent = s.phase;
        const txt = document.createElement("span");
        txt.textContent = s.text;
        li.append(cb, badge, txt);
        ul.appendChild(li);
      });
      card.append(header, ul);
      container.appendChild(card);
    });
  }

  // Training Script Generator
  function buildTrainingScript() {
    const type = $("trainType").value;
    const model = $("trainModel").value.trim() || "Qwen/Qwen2.5-Coder-7B-Instruct";
    const dataset = $("trainDataset").value.trim() || "dataset/kolistefre_code.jsonl";
    const rank = parseInt($("trainRank").value, 10) || 16;
    const epochs = parseInt($("trainEpochs").value, 10) || 3;

    if (type === "rag") {
      return `# Kolistefre AI — RAG Ingestion Pipeline (NOT model fine-tuning)
# Run in an external Python environment with sentence-transformers + faiss-cpu
from pathlib import Path
import json
import faiss
from sentence_transformers import SentenceTransformer

DATA_PATH = Path("${dataset}")
MODEL_NAME = "BAAI/bge-small-en-v1.5"

docs = [line.strip() for line in DATA_PATH.read_text(encoding="utf-8").splitlines() if line.strip()]
encoder = SentenceTransformer(MODEL_NAME)
embeddings = encoder.encode(docs, normalize_embeddings=True)

index = faiss.IndexFlatIP(embeddings.shape[1])
index.add(embeddings)
faiss.write_index(index, "kolistefre_rag.index")
Path("kolistefre_rag_docs.json").write_text(json.dumps(docs, indent=2), encoding="utf-8")
print(f"Indexed {len(docs)} documents to kolistefre_rag.index")`;
    }

    const q4 = type === "qlora";
    return `# Kolistefre AI — ${q4 ? "QLoRA (4-bit)" : "LoRA"} Fine-Tuning Script
# Execute on an external CUDA GPU (RunPod, Lambda Labs, Modal, Colab, or Vertex AI)
import torch
from datasets import load_dataset
from transformers import AutoModelForCausalLM, AutoTokenizer, TrainingArguments, Trainer${q4 ? ", BitsAndBytesConfig" : ""}
from peft import LoraConfig, get_peft_model${q4 ? ", prepare_model_for_kbit_training" : ""}

BASE_MODEL = "${model}"
DATASET_PATH = "${dataset}"
OUTPUT_DIR = "./kolistefre-coder-adapter"

tokenizer = AutoTokenizer.from_pretrained(BASE_MODEL)
tokenizer.pad_token = tokenizer.eos_token

${q4 ? `bnb_config = BitsAndBytesConfig(
    load_in_4bit=True,
    bnb_4bit_quant_type="nf4",
    bnb_4bit_compute_dtype=torch.bfloat16,
)
model = AutoModelForCausalLM.from_pretrained(BASE_MODEL, quantization_config=bnb_config, device_map="auto")
model = prepare_model_for_kbit_training(model)` : `model = AutoModelForCausalLM.from_pretrained(BASE_MODEL, torch_dtype=torch.bfloat16, device_map="auto")`}

lora_config = LoraConfig(
    r=${rank},
    lora_alpha=${rank * 2},
    lora_dropout=0.05,
    target_modules=["q_proj", "k_proj", "v_proj", "o_proj"],
    task_type="CAUSAL_LM",
)
model = get_peft_model(model, lora_config)
dataset = load_dataset("json", data_files=DATASET_PATH, split="train")

def tokenize(row):
    text = row.get("text") or f"### Instruction:\\n{row.get('instruction','')}\\n### Response:\\n{row.get('output','')}"
    tok = tokenizer(text, truncation=True, max_length=2048, padding="max_length")
    tok["labels"] = tok["input_ids"].copy()
    return tok

tokenized = dataset.map(tokenize, remove_columns=dataset.column_names)
args = TrainingArguments(
    output_dir=OUTPUT_DIR,
    num_train_epochs=${epochs},
    per_device_train_batch_size=2,
    gradient_accumulation_steps=4,
    learning_rate=2e-4,
    logging_steps=10,
    save_strategy="epoch",
    bf16=torch.cuda.is_available(),
)
trainer = Trainer(model=model, args=args, train_dataset=tokenized)
trainer.train()
model.save_pretrained(OUTPUT_DIR)
print("Training finished. Adapter saved to", OUTPUT_DIR)`;
  }

  function renderTrainingScript() {
    $("trainingScriptOutput").textContent = buildTrainingScript();
  }

  ["trainType", "trainModel", "trainDataset", "trainRank", "trainEpochs"].forEach((id) => {
    $(id).addEventListener("input", renderTrainingScript);
    $(id).addEventListener("change", renderTrainingScript);
  });

  $("copyScriptBtn").addEventListener("click", async () => {
    try {
      await navigator.clipboard.writeText(buildTrainingScript());
      toast("Script copied");
    } catch (_) {
      toast("Copy failed");
    }
  });

  $("downloadScriptBtn").addEventListener("click", () => {
    const type = $("trainType").value;
    downloadBlob(`kolistefre_${type}_script.py`, buildTrainingScript(), "text/x-python");
  });

  function downloadBlob(filename, content, mime) {
    const blob = new Blob([content], { type: mime });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  }

  // Init
  applySettingsUI();
  renderProviderSelectors();
  renderProviders();
  renderFiles();
  runPreview();
  renderTrainingScript();
  renderAgentRuns();
  updateCounters();
})();
