(function () {
  "use strict";

  const KEYS = {
    theme: "kolistefre_theme",
    providers: "kolistefre_providers",
    activeProvider: "kolistefre_active_provider",
    history: "kolistefre_history",
    buildMessages: "kolistefre_build_messages",
    agentRuns: "kolistefre_agent_runs",
    studioFiles: "kolistefre_studio_files",
    projects: "kolistefre_projects",
    activeProject: "kolistefre_active_project",
    settings: "kolistefre_settings"
  };

  const DEFAULT_SETTINGS = { temperature: 0.4, maxTokens: 2048, topP: 0.95 };

  const PROVIDER_DEFAULTS = {
    webllm: {
      name: "Free Local AI",
      url: "in-browser://webgpu",
      model: "Qwen2.5-Coder-1.5B-Instruct-q4f16_1-MLC"
    },
    gemini: {
      name: "Gemini API",
      url: "https://generativelanguage.googleapis.com/v1beta",
      model: "gemini-2.5-flash"
    },
    openai: {
      name: "OpenAI-Compatible",
      url: "https://api.openai.com/v1",
      model: "gpt-4o-mini"
    },
    ollama: {
      name: "Ollama Server",
      url: "http://localhost:11434",
      model: "qwen2.5-coder:7b"
    }
  };

  const legacyFiles = loadJson(KEYS.studioFiles, clone(window.KOLISTEFRE_TEMPLATES.dashboard));
  const initialProjects = loadJson(KEYS.projects, [
    { id: "proj_default", name: "My Web App", files: legacyFiles }
  ]);
  const initialActiveProj = localStorage.getItem(KEYS.activeProject) || initialProjects[0].id;
  const matchedProj = initialProjects.find((p) => p.id === initialActiveProj) || initialProjects[0];

  const state = {
    providers: loadJson(KEYS.providers, []),
    activeProviderId: localStorage.getItem(KEYS.activeProvider) || "",
    settings: loadJson(KEYS.settings, { ...DEFAULT_SETTINGS }),
    messages: [],
    buildMessages: loadJson(KEYS.buildMessages, []),
    attachment: null,
    history: loadJson(KEYS.history, []),
    agentRuns: loadJson(KEYS.agentRuns, []),
    projects: initialProjects,
    activeProjectId: matchedProj.id,
    studioFiles: clone(matchedProj.files || legacyFiles),
    lastSnapshot: null,
    lastConsoleError: "",
    activeFile: Object.keys(matchedProj.files || legacyFiles)[0] || "index.html",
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

  // Navigation & Drawers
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
    if (name === "prompt") renderPromptMessages();
    if (name === "build") renderBuildMessages();
  }

  $("menuToggle").addEventListener("click", () => sidebar.classList.toggle("open"));
  $("settingsToggle").addEventListener("click", () => {
    if (window.innerWidth <= 1100) {
      inspector.classList.toggle("open");
    } else {
      workspace.classList.toggle("inspector-hidden");
    }
  });
  $("closeInspectorBtn").addEventListener("click", () => inspector.classList.remove("open"));

  // Segmented Preview / Code toggle
  document.querySelectorAll(".seg-btn").forEach((btn) => {
    btn.addEventListener("click", () => {
      const pane = btn.dataset.pane;
      document.querySelectorAll(".seg-btn").forEach((b) => b.classList.toggle("active", b === btn));
      $("previewStage").classList.toggle("active", pane === "preview");
      $("codeStage").classList.toggle("active", pane === "code");
      if (pane === "preview") runPreview();
    });
  });

  // Connect Modal
  function openConnectModal() {
    $("connectModal").classList.remove("hidden");
  }
  function closeConnectModal() {
    $("connectModal").classList.add("hidden");
  }

  $("connectTriggerBtn").addEventListener("click", openConnectModal);
  $("openConnectModalBtn").addEventListener("click", openConnectModal);
  $("closeConnectModalBtn").addEventListener("click", closeConnectModal);
  $("cancelConnectBtn").addEventListener("click", closeConnectModal);
  $("connectModal").addEventListener("click", (e) => {
    if (e.target.id === "connectModal") closeConnectModal();
  });

  function updateModalFieldVisibility() {
    const isLocal = $("modalProvType").value === "webllm";
    $("modalUrlField").classList.toggle("hidden", isLocal);
    $("modalKeyField").classList.toggle("hidden", isLocal);
    $("modalLocalNote").classList.toggle("hidden", !isLocal);
  }

  function showLocalProgress(target, report) {
    const wrap = $(target === "modal" ? "modalLocalProgress" : "localProgressBar");
    const txt = $(target === "modal" ? "modalProgressText" : "localProgressText");
    const fill = $(target === "modal" ? "modalProgressFill" : "localProgressFill");
    if (!report) {
      wrap.classList.add("hidden");
      return;
    }
    wrap.classList.remove("hidden");
    const pct = Math.max(2, Math.min(100, Math.round((report.progress || 0) * 100)));
    fill.style.width = `${pct}%`;
    txt.textContent = report.text || `Loading model… ${pct}%`;
  }

  function syncProviderPreset(typeSelId, urlId, modelId, onSync) {
    $(typeSelId).addEventListener("change", () => {
      const preset = PROVIDER_DEFAULTS[$(typeSelId).value];
      if (!preset) return;
      $(urlId).value = preset.url;
      $(modelId).value = preset.model;
      if (onSync) onSync();
    });
  }
  syncProviderPreset("modalProvType", "modalProvUrl", "modalProvModel", updateModalFieldVisibility);
  syncProviderPreset("provType", "provUrl", "provModel");
  updateModalFieldVisibility();

  $("saveConnectBtn").addEventListener("click", async () => {
    const type = $("modalProvType").value;
    const baseUrl = type === "webllm" ? "in-browser://webgpu" : $("modalProvUrl").value.trim().replace(/\/+$/, "");
    const model = $("modalProvModel").value.trim();
    const apiKey = type === "webllm" ? "" : $("modalProvKey").value.trim();
    if (!model || (type !== "webllm" && !baseUrl)) {
      toast("Enter required provider fields");
      return;
    }
    if ((type === "gemini" || type === "openai") && !apiKey) {
      toast("Enter an API key for this provider");
      return;
    }

    if (type === "webllm") {
      if (!window.KolistefreLocalAI || !window.KolistefreLocalAI.isSupported()) {
        toast("WebGPU not supported here — use Chrome/Edge or Ollama");
        showLocalProgress("modal", { progress: 0, text: "WebGPU unavailable in this browser. Switch to Ollama or API." });
        return;
      }
      const btn = $("saveConnectBtn");
      btn.disabled = true;
      btn.textContent = "Loading…";
      try {
        await window.KolistefreLocalAI.load(model, (rep) => showLocalProgress("modal", rep));
        showLocalProgress("modal", null);
        const name = `Free Local AI (${model.split("-Instruct")[0]})`;
        addProvider({ name, type, baseUrl, model, apiKey: "" });
        closeConnectModal();
      } catch (err) {
        showLocalProgress("modal", { progress: 0, text: `Load failed: ${err.message}` });
      } finally {
        btn.disabled = false;
        btn.textContent = "Save & Connect";
      }
      return;
    }

    const name = `${PROVIDER_DEFAULTS[type]?.name || type} (${model})`;
    addProvider({ name, type, baseUrl, model, apiKey });
    $("modalProvKey").value = "";
    closeConnectModal();
  });

  function addProvider({ name, type, baseUrl, model, apiKey }) {
    const prov = { id: "prov_" + Date.now(), name, type, baseUrl, model, apiKey };
    state.providers.push(prov);
    state.activeProviderId = prov.id;
    saveJson(KEYS.providers, state.providers);
    localStorage.setItem(KEYS.activeProvider, prov.id);
    renderProviderSelectors();
    renderProviders();
    toast("Model connected");
  }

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

  function getActiveProvider() {
    return state.providers.find((p) => p.id === state.activeProviderId) || null;
  }

  function updateConnectionBadge() {
    const prov = getActiveProvider();
    const badge = $("connectTriggerBtn");
    const text = $("connectionText");
    if (prov) {
      badge.classList.add("connected");
      text.textContent = prov.model;
    } else {
      badge.classList.remove("connected");
      text.textContent = "Connect Model";
    }
  }

  function renderProviderSelectors() {
    const sel = $("activeProviderSelect");
    sel.innerHTML = "";
    if (!state.providers.length) {
      const opt = document.createElement("option");
      opt.value = "";
      opt.textContent = "No model connected";
      sel.appendChild(opt);
    } else {
      state.providers.forEach((p) => {
        const opt = document.createElement("option");
        opt.value = p.id;
        opt.textContent = `${p.name}`;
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
    const name = $("provName").value.trim() || PROVIDER_DEFAULTS[$("provType").value]?.name || "Provider";
    const type = $("provType").value;
    const baseUrl = $("provUrl").value.trim().replace(/\/+$/, "");
    const model = $("provModel").value.trim();
    const apiKey = $("provKey").value.trim();
    if (!baseUrl || !model) {
      toast("Enter base URL and model ID");
      return;
    }
    addProvider({ name, type, baseUrl, model, apiKey });
    $("provKey").value = "";
  });

  function renderProviders() {
    const container = $("providersList");
    container.innerHTML = "";
    if (!state.providers.length) {
      const p = document.createElement("p");
      p.className = "hint-note";
      p.textContent = "No model connected yet. Add Gemini API, an OpenAI-compatible server, or Ollama above.";
      container.appendChild(p);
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
      out.textContent = "Click Connect above to load Free Local AI or add a server.";
      openConnectModal();
      return;
    }
    if (prov.type === "webllm") {
      if (!window.KolistefreLocalAI?.isSupported()) {
        out.textContent = "WebGPU unavailable in this browser.";
        return;
      }
      out.textContent = window.KolistefreLocalAI.getLoadedModelId() === prov.model
        ? "Ready · running locally via WebGPU (no API)"
        : "Not downloaded yet — click Connect or send a prompt to load.";
      return;
    }
    const headers = {};
    let probeUrl = "";
    if (prov.type === "gemini") {
      probeUrl = `${prov.baseUrl}/models/${encodeURIComponent(prov.model)}`;
      headers["x-goog-api-key"] = prov.apiKey || "";
    } else if (prov.type === "ollama") {
      probeUrl = `${prov.baseUrl}/api/tags`;
      if (prov.apiKey) headers["Authorization"] = `Bearer ${prov.apiKey}`;
    } else {
      probeUrl = `${prov.baseUrl}/models`;
      if (prov.apiKey) headers["Authorization"] = `Bearer ${prov.apiKey}`;
    }
    out.textContent = "Testing connection…";
    const start = performance.now();
    try {
      const res = await fetch(probeUrl, { headers });
      const ms = Math.round(performance.now() - start);
      out.textContent = res.ok ? `Connected · HTTP ${res.status} (${ms} ms)` : `HTTP ${res.status} (${ms} ms)`;
    } catch (err) {
      out.textContent = `Connection failed: ${err.message} (check URL, HTTPS & CORS)`;
    }
  });

  // Real Inference Helper (Free WebLLM / Gemini / OpenAI-compatible / Ollama)
  async function callModelApi(prov, systemText, historyMessages) {
    if (prov.type === "webllm") {
      const localMessages = [];
      if (systemText) localMessages.push({ role: "system", content: systemText });
      historyMessages.forEach((m) => {
        if (m.role === "user" || m.role === "assistant") {
          localMessages.push({ role: m.role, content: m.apiContent || m.content });
        }
      });
      try {
        return await window.KolistefreLocalAI.chat(
          localMessages,
          {
            model: prov.model,
            temperature: state.settings.temperature,
            topP: state.settings.topP,
            maxTokens: Math.min(state.settings.maxTokens, 1536)
          },
          (rep) => showLocalProgress("main", rep)
        );
      } finally {
        showLocalProgress("main", null);
      }
    }

    if (prov.type === "gemini") {
      const contents = historyMessages
        .filter((m) => m.role === "user" || m.role === "assistant")
        .map((m) => ({
          role: m.role === "assistant" ? "model" : "user",
          parts: [{ text: m.apiContent || m.content }]
        }));
      const body = {
        contents,
        generationConfig: {
          temperature: state.settings.temperature,
          topP: state.settings.topP,
          maxOutputTokens: state.settings.maxTokens
        }
      };
      if (systemText) {
        body.systemInstruction = { parts: [{ text: systemText }] };
      }
      const res = await fetch(`${prov.baseUrl}/models/${encodeURIComponent(prov.model)}:generateContent`, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "x-goog-api-key": prov.apiKey || ""
        },
        body: JSON.stringify(body)
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}: ${await res.text()}`);
      const data = await res.json();
      const parts = data.candidates?.[0]?.content?.parts || [];
      return parts.map((p) => p.text || "").join("") || "(Empty response)";
    }

    const apiMessages = [];
    if (systemText) apiMessages.push({ role: "system", content: systemText });
    historyMessages.forEach((m) => {
      if (m.role === "user" || m.role === "assistant") {
        apiMessages.push({ role: m.role, content: m.apiContent || m.content });
      }
    });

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
          options: {
            temperature: state.settings.temperature,
            top_p: state.settings.topP,
            num_predict: state.settings.maxTokens
          }
        })
      });
      if (!res.ok) throw new Error(`HTTP ${res.status}: ${await res.text()}`);
      const data = await res.json();
      return data.message?.content || "(Empty response)";
    }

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
    return data.choices?.[0]?.message?.content || "(Empty response)";
  }

  // Safe Rendering with Copy & Apply-to-Preview on code blocks
  function renderSafeRichText(container, text, allowApply) {
    const regex = /```([a-zA-Z0-9_-]*)\n?([\s\S]*?)```/g;
    let lastIndex = 0;
    let match;
    while ((match = regex.exec(text)) !== null) {
      if (match.index > lastIndex) {
        const plain = text.slice(lastIndex, match.index);
        if (plain.trim()) {
          const span = document.createElement("span");
          span.textContent = plain;
          container.appendChild(span);
        }
      }
      const lang = (match[1] || "code").toLowerCase();
      const codeText = match[2] || "";
      const wrap = document.createElement("div");
      wrap.className = "code-block-wrap";

      const bar = document.createElement("div");
      bar.className = "code-block-bar";
      const label = document.createElement("span");
      label.textContent = lang;

      const btns = document.createElement("div");
      btns.className = "header-actions";
      const copyBtn = document.createElement("button");
      copyBtn.type = "button";
      copyBtn.className = "btn btn-ghost btn-xs";
      copyBtn.textContent = "Copy";
      copyBtn.onclick = async () => {
        try {
          await navigator.clipboard.writeText(codeText);
          toast("Copied code");
        } catch (_) {}
      };
      btns.appendChild(copyBtn);

      if (allowApply && ["html", "css", "js", "javascript"].includes(lang)) {
        const applyBtn = document.createElement("button");
        applyBtn.type = "button";
        applyBtn.className = "btn btn-primary btn-xs";
        applyBtn.textContent = "Apply to Preview";
        applyBtn.onclick = () => {
          const target = lang === "css" ? "styles.css" : (lang === "js" || lang === "javascript") ? "app.js" : "index.html";
          state.lastSnapshot = clone(state.studioFiles);
          $("revertBtn").disabled = false;
          state.studioFiles[target] = codeText;
          state.activeFile = target;
          persistActiveProject();
          renderFileTabs();
          runPreview();
          toast(`Applied to ${target}`);
        };
        btns.appendChild(applyBtn);
      }

      bar.append(label, btns);
      const pre = document.createElement("pre");
      const code = document.createElement("code");
      code.textContent = codeText;
      pre.appendChild(code);
      wrap.append(bar, pre);
      container.appendChild(wrap);
      lastIndex = regex.lastIndex;
    }
    if (lastIndex < text.length) {
      const tail = text.slice(lastIndex);
      if (tail.trim()) {
        const span = document.createElement("span");
        span.textContent = tail;
        container.appendChild(span);
      }
    }
  }

  function createSetupNoticeCard() {
    const box = document.createElement("div");
    box.className = "setup-notice";
    const p = document.createElement("p");
    p.textContent = "Connect a Gemini API key, OpenAI-compatible server, or Ollama endpoint to generate live AI responses directly in your browser.";
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "btn btn-primary btn-sm";
    btn.style.alignSelf = "flex-start";
    btn.textContent = "Connect Model";
    btn.onclick = openConnectModal;
    box.append(p, btn);
    return box;
  }

  function renderMessageList(feedId, list, options) {
    const feed = $(feedId);
    feed.innerHTML = "";
    if (!list.length) {
      feed.appendChild(options.emptyBuilder());
      return;
    }
    list.forEach((m) => {
      const card = document.createElement("div");
      card.className = "msg-card " + (m.role === "user" ? "user" : m.role === "error" ? "error" : "assistant");
      const role = document.createElement("div");
      role.className = "msg-role";
      role.textContent = m.role === "user" ? "You" : m.role === "error" ? "Notice" : (m.model || "Model");
      const body = document.createElement("div");
      body.className = "msg-body";
      renderSafeRichText(body, m.content, options.allowApply);
      card.append(role, body);
      if (m.appliedFiles && m.appliedFiles.length) {
        const badge = document.createElement("div");
        badge.className = "applied-badge";
        badge.textContent = `Applied & previewed: ${m.appliedFiles.join(", ")}`;
        card.appendChild(badge);
      }
      feed.appendChild(card);
    });
    feed.scrollTop = feed.scrollHeight;
  }

  // Split Build Chat
  function renderBuildMessages() {
    renderMessageList("buildChatFeed", state.buildMessages, {
      allowApply: true,
      emptyBuilder: () => {
        const wrap = document.createElement("div");
        wrap.style.display = "flex";
        wrap.style.flexDirection = "column";
        wrap.style.gap = "10px";
        if (!getActiveProvider()) {
          wrap.appendChild(createSetupNoticeCard());
        }
        const label = document.createElement("div");
        label.className = "hint-note";
        label.textContent = "Quick starter ideas (requires a connected model):";
        wrap.appendChild(label);

        [
          "Build a modern calculator app using separate html, css, and js code blocks.",
          "Create a clean todo app with dark obsidian styling and localStorage saving.",
          "Update index.html and styles.css into a sleek AI startup landing card."
        ].forEach((idea) => {
          const btn = document.createElement("button");
          btn.type = "button";
          btn.className = "starter-card";
          btn.textContent = idea;
          btn.onclick = () => {
            $("buildPromptInput").value = idea;
            $("buildPromptInput").focus();
          };
          wrap.appendChild(btn);
        });
        return wrap;
      }
    });
  }

  function setLoopPhase(phase) {
    const bar = $("agentLoopBar");
    if (!phase) {
      bar.classList.add("hidden");
      return;
    }
    bar.classList.remove("hidden");
    const order = ["PLAN", "EXECUTE", "OBSERVE", "COMPLETE"];
    const targetIdx = order.indexOf(phase);
    bar.querySelectorAll(".loop-pill").forEach((pill) => {
      const idx = order.indexOf(pill.dataset.phase);
      pill.classList.remove("active", "done");
      if (phase === "COMPLETE" || idx < targetIdx) pill.classList.add("done");
      else if (idx === targetIdx) pill.classList.add("active");
    });
  }

  function extractGeneratedFiles(replyText) {
    const files = {};
    const regex = /```([a-zA-Z0-9_.:-]+)?\n([\s\S]*?)```/g;
    let match;
    while ((match = regex.exec(replyText)) !== null) {
      const header = (match[1] || "").trim();
      const body = match[2] || "";
      if (!body.trim()) continue;
      if (header.includes(":")) {
        const path = header.split(":")[1].trim();
        if (path && !path.includes("..")) {
          files[path] = body;
          continue;
        }
      }
      const lang = header.toLowerCase();
      if (lang === "html") files["index.html"] = body;
      else if (lang === "css") files["styles.css"] = body;
      else if (lang === "js" || lang === "javascript") files["app.js"] = body;
    }
    return files;
  }

  function persistActiveProject() {
    const proj = state.projects.find((p) => p.id === state.activeProjectId);
    if (proj) proj.files = clone(state.studioFiles);
    saveJson(KEYS.projects, state.projects);
    saveJson(KEYS.studioFiles, state.studioFiles);
  }

  function renderProjectSelect() {
    const sel = $("projectSelect");
    sel.innerHTML = "";
    state.projects.forEach((p) => {
      const opt = document.createElement("option");
      opt.value = p.id;
      opt.textContent = p.name;
      if (p.id === state.activeProjectId) opt.selected = true;
      sel.appendChild(opt);
    });
  }

  $("projectSelect").addEventListener("change", (e) => {
    const next = state.projects.find((p) => p.id === e.target.value);
    if (!next) return;
    state.activeProjectId = next.id;
    state.studioFiles = clone(next.files || window.KOLISTEFRE_TEMPLATES.blank);
    state.activeFile = Object.keys(state.studioFiles)[0] || "index.html";
    localStorage.setItem(KEYS.activeProject, next.id);
    renderFileTabs();
    runPreview();
    toast(`Opened ${next.name}`);
  });

  $("newProjectBtn").addEventListener("click", () => {
    const name = prompt("New project name:", `App ${state.projects.length + 1}`);
    if (!name || !name.trim()) return;
    const proj = {
      id: "proj_" + Date.now(),
      name: name.trim(),
      files: clone(window.KOLISTEFRE_TEMPLATES.blank)
    };
    state.projects.push(proj);
    state.activeProjectId = proj.id;
    state.studioFiles = clone(proj.files);
    state.activeFile = "index.html";
    state.lastSnapshot = null;
    $("revertBtn").disabled = true;
    saveJson(KEYS.projects, state.projects);
    localStorage.setItem(KEYS.activeProject, proj.id);
    renderProjectSelect();
    renderFileTabs();
    runPreview();
    toast(`Created ${proj.name}`);
  });

  $("revertBtn").addEventListener("click", () => {
    if (!state.lastSnapshot) return;
    state.studioFiles = clone(state.lastSnapshot);
    state.lastSnapshot = null;
    $("revertBtn").disabled = true;
    persistActiveProject();
    renderFileTabs();
    runPreview();
    toast("Reverted last AI edit");
  });

  function buildStandaloneHtml() {
    let html = state.studioFiles["index.html"] || "<body><p>Empty project</p></body>";
    const css = state.studioFiles["styles.css"] || "";
    const js = state.studioFiles["app.js"] || "";
    html = html
      .replace(/<link[^>]*href=["']styles\.css["'][^>]*>/i, () => `<style>${css}</style>`)
      .replace(/<script[^>]*src=["']app\.js["'][^>]*><\/script>/i, () => `<script>${js}<\/script>`);
    if (!/<style>/i.test(html) && css.trim()) html = `<style>${css}</style>\n` + html;
    if (!/<script>/i.test(html) && js.trim()) html += `\n<script>${js}<\/script>`;
    return html;
  }

  $("exportAppBtn").addEventListener("click", () => {
    const proj = state.projects.find((p) => p.id === state.activeProjectId);
    const slug = (proj?.name || "kolistefre_app").toLowerCase().replace(/[^a-z0-9]+/g, "_");
    downloadBlob(`${slug}.html`, buildStandaloneHtml(), "text/html");
    toast("Exported standalone HTML app");
  });

  async function runBuildPrompt(overridePrompt) {
    const input = $("buildPromptInput");
    const raw = (overridePrompt !== undefined ? overridePrompt : input.value).trim();
    if (!raw) return;

    const prov = getActiveProvider();
    if (!prov) {
      openConnectModal();
      toast("Connect a model to run Kolistefre Agent");
      return;
    }

    const fileSnapshot = Object.entries(state.studioFiles)
      .map(([name, content]) => `--- ${name} ---\n${String(content).slice(0, 5000)}`)
      .join("\n\n");

    state.buildMessages.push({
      role: "user",
      content: raw,
      apiContent: `${raw}\n\nCurrent project files:\n${fileSnapshot}`
    });
    if (overridePrompt === undefined) input.value = "";
    renderBuildMessages();

    const btn = $("buildSendBtn");
    btn.disabled = true;
    btn.textContent = "…";
    setLoopPhase("PLAN");

    try {
      const sys = [
        "You are Kolistefre Agent inside a live web app builder.",
        "Return a concise 1-2 sentence explanation followed by COMPLETE updated files using fenced blocks labeled ```html, ```css, and ```js (or ```html:filename.html for extra files).",
        "Never use placeholders like '// rest of code'. Ensure HTML links styles.css and app.js cleanly."
      ].join(" ");
      setLoopPhase("EXECUTE");
      const reply = await callModelApi(prov, sys, state.buildMessages);

      const generated = extractGeneratedFiles(reply);
      const generatedNames = Object.keys(generated);
      const appliedFiles = [];

      if ($("autoApplyToggle").checked && generatedNames.length > 0) {
        setLoopPhase("OBSERVE");
        state.lastSnapshot = clone(state.studioFiles);
        $("revertBtn").disabled = false;
        generatedNames.forEach((fileName) => {
          state.studioFiles[fileName] = generated[fileName];
          appliedFiles.push(fileName);
        });
        if (!appliedFiles.includes(state.activeFile)) {
          state.activeFile = appliedFiles[0];
        }
        persistActiveProject();
        renderFileTabs();
        document.querySelector('.seg-btn[data-pane="preview"]')?.click();
        runPreview();
      }

      state.buildMessages.push({
        role: "assistant",
        content: reply,
        model: prov.model,
        appliedFiles
      });
      saveJson(KEYS.buildMessages, state.buildMessages.slice(-24));
      renderBuildMessages();
      setLoopPhase("COMPLETE");
      if (appliedFiles.length) toast(`Built & previewed ${appliedFiles.join(", ")}`);
    } catch (err) {
      setLoopPhase(null);
      state.buildMessages.push({ role: "error", content: `Request failed: ${err.message}` });
      renderBuildMessages();
    } finally {
      btn.disabled = false;
      btn.textContent = "Build";
    }
  }

  $("buildSendBtn").addEventListener("click", () => runBuildPrompt());
  $("buildPromptInput").addEventListener("keydown", (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key === "Enter") {
      e.preventDefault();
      runBuildPrompt();
    }
  });
  $("clearBuildChatBtn").addEventListener("click", () => {
    state.buildMessages = [];
    setLoopPhase(null);
    saveJson(KEYS.buildMessages, []);
    renderBuildMessages();
  });
  $("fixErrorBtn").addEventListener("click", () => {
    if (!state.lastConsoleError) return;
    runBuildPrompt(`Fix this runtime error observed in the live preview console:\n${state.lastConsoleError}`);
  });

  // Create Prompt View
  function renderPromptMessages() {
    renderMessageList("chatMessages", state.messages, {
      allowApply: true,
      emptyBuilder: () => {
        const empty = document.createElement("div");
        empty.className = "empty-state";
        const mark = document.createElement("div");
        mark.className = "empty-mark";
        mark.textContent = "K";
        const h2 = document.createElement("h2");
        h2.textContent = "Start building with Kolistefre AI";
        const p = document.createElement("p");
        p.textContent = "Run prompts with your own Gemini API key, OpenAI-compatible endpoint, or Ollama server.";
        empty.append(mark, h2, p);
        if (!getActiveProvider()) {
          empty.appendChild(createSetupNoticeCard());
        }
        const grid = document.createElement("div");
        grid.className = "starter-grid";
        grid.style.marginTop = "14px";
        [
          "Design a modular FastAPI backend architecture with Docker sandboxing.",
          "Explain RAG ingestion vs. LoRA/QLoRA fine-tuning for coding models.",
          "Generate a clean responsive HTML/CSS/JS pricing page."
        ].forEach((promptText) => {
          const btn = document.createElement("button");
          btn.type = "button";
          btn.className = "starter-card";
          btn.textContent = promptText;
          btn.onclick = () => {
            $("promptInput").value = promptText;
            updateCounters();
            $("promptInput").focus();
          };
          grid.appendChild(btn);
        });
        empty.appendChild(grid);
        return empty;
      }
    });
    updateCounters();
  }

  function updateCounters() {
    $("charCount").textContent = String($("promptInput").value.length);
    $("msgCount").textContent = String(state.messages.length + state.buildMessages.length);
  }

  $("promptInput").addEventListener("input", updateCounters);
  $("promptInput").addEventListener("keydown", (e) => {
    if ((e.ctrlKey || e.metaKey) && e.key === "Enter") {
      e.preventDefault();
      runPrompt();
    }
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

  async function runPrompt() {
    const input = $("promptInput");
    const rawText = input.value.trim();
    if (!rawText) return;

    const prov = getActiveProvider();
    if (!prov) {
      openConnectModal();
      toast("Connect a model to run prompts");
      return;
    }

    const fullText = state.attachment
      ? `${rawText}\n\n[Attached file: ${state.attachment.name}]\n\`\`\`\n${state.attachment.content}\n\`\`\``
      : rawText;

    state.messages.push({ role: "user", content: rawText, apiContent: fullText });
    if ($("sessionTitle").textContent === "Untitled prompt") {
      $("sessionTitle").textContent = rawText.slice(0, 42);
    }
    input.value = "";
    state.attachment = null;
    $("attachmentChip").classList.add("hidden");
    renderPromptMessages();

    const runBtn = $("runBtn");
    runBtn.disabled = true;
    runBtn.textContent = "Running…";

    try {
      const reply = await callModelApi(prov, $("systemPromptInput").value.trim(), state.messages);
      state.messages.push({ role: "assistant", content: reply, model: prov.model });
      renderPromptMessages();
      autoSaveSession();
    } catch (err) {
      state.messages.push({ role: "error", content: `Request failed: ${err.message}` });
      renderPromptMessages();
    } finally {
      runBtn.disabled = false;
      runBtn.textContent = "Run";
    }
  }

  $("runBtn").addEventListener("click", runPrompt);

  $("clearChatBtn").addEventListener("click", () => {
    state.messages = [];
    $("sessionTitle").textContent = "Untitled prompt";
    renderPromptMessages();
  });

  $("newSessionBtn").addEventListener("click", () => {
    state.sessionId = "sess_" + Date.now();
    state.messages = [];
    $("sessionTitle").textContent = "Untitled prompt";
    switchView("prompt");
    renderPromptMessages();
    toast("New session started");
  });

  function autoSaveSession() {
    if (!state.messages.length) return;
    const item = {
      id: state.sessionId,
      title: $("sessionTitle").textContent,
      systemPrompt: $("systemPromptInput").value,
      messages: state.messages.map((m) => ({ role: m.role, content: m.content, model: m.model })),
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
        renderPromptMessages();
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

  // File Tabs & Live Preview (safe replacer functions to preserve '$' chars)
  function renderFileTabs() {
    const tabs = $("fileTabs");
    tabs.innerHTML = "";
    Object.keys(state.studioFiles).forEach((name) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "file-tab" + (name === state.activeFile ? " active" : "");
      btn.textContent = name;
      btn.onclick = () => {
        state.activeFile = name;
        $("codeEditor").value = state.studioFiles[name] || "";
        renderFileTabs();
      };
      tabs.appendChild(btn);
    });
    $("codeEditor").value = state.studioFiles[state.activeFile] || "";
  }

  $("codeEditor").addEventListener("input", () => {
    state.studioFiles[state.activeFile] = $("codeEditor").value;
    persistActiveProject();
  });

  $("templateSelect").addEventListener("change", (e) => {
    const tpl = window.KOLISTEFRE_TEMPLATES[e.target.value];
    if (!tpl) return;
    state.lastSnapshot = clone(state.studioFiles);
    $("revertBtn").disabled = false;
    state.studioFiles = clone(tpl);
    state.activeFile = Object.keys(state.studioFiles)[0];
    persistActiveProject();
    renderFileTabs();
    runPreview();
    toast("Template loaded");
  });

  $("addFileBtn").addEventListener("click", () => {
    const name = prompt("New filename (e.g. utils.js or page.html):");
    if (!name) return;
    const clean = name.trim();
    if (!clean) return;
    if (!(clean in state.studioFiles)) state.studioFiles[clean] = "";
    state.activeFile = clean;
    persistActiveProject();
    renderFileTabs();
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
    if (level === "error") {
      state.lastConsoleError = text;
      $("fixErrorBtn").classList.remove("hidden");
    }
  }

  $("clearConsoleBtn").addEventListener("click", () => {
    $("consoleOutput").innerHTML = "";
    state.lastConsoleError = "";
    $("fixErrorBtn").classList.add("hidden");
  });

  window.addEventListener("message", (event) => {
    if (event.data && event.data.__kolistefreConsole) {
      logConsole(event.data.level || "log", event.data.text || "");
    }
  });

  function runPreview() {
    $("consoleOutput").innerHTML = "";
    state.lastConsoleError = "";
    $("fixErrorBtn").classList.add("hidden");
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
      .replace(/<link[^>]*href=["']styles\.css["'][^>]*>/i, () => `<style>${css}</style>`)
      .replace(/<script[^>]*src=["']app\.js["'][^>]*><\/script>/i, () => `<script>${js}<\/script>`);

    if (/<\/head>/i.test(html)) {
      html = html.replace(/<\/head>/i, () => consoleBridge + "</head>");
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
          { phase: "EXECUTE", text: "Apply minimal targeted fix in Build Workspace" },
          { phase: "OBSERVE", text: "Check live preview console output" },
          { phase: "VERIFY", text: "Confirm original error no longer reproduces" },
          { phase: "COMPLETE", text: "Document root cause and push fix" }
        ]
      : [
          { phase: "PLAN", text: `Break down architecture for: ${goal}` },
          { phase: "EXECUTE", text: "Build or edit files in Build Workspace" },
          { phase: "OBSERVE", text: "Review console logs and edge cases" },
          { phase: "DEBUG", text: "Fix layout, syntax, or runtime bugs" },
          { phase: "VERIFY", text: "Verify responsive layout and behavior" },
          { phase: "COMPLETE", text: "Push verified changes to GitHub" }
        ];

    state.agentRuns.unshift({
      id: "run_" + Date.now(),
      goal,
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
from pathlib import Path
import json
import faiss
from sentence_transformers import SentenceTransformer

DATA_PATH = Path("${dataset}")
encoder = SentenceTransformer("BAAI/bge-small-en-v1.5")
docs = [line.strip() for line in DATA_PATH.read_text(encoding="utf-8").splitlines() if line.strip()]
embeddings = encoder.encode(docs, normalize_embeddings=True)
index = faiss.IndexFlatIP(embeddings.shape[1])
index.add(embeddings)
faiss.write_index(index, "kolistefre_rag.index")
Path("kolistefre_rag_docs.json").write_text(json.dumps(docs, indent=2), encoding="utf-8")
print(f"Indexed {len(docs)} documents")`;
    }

    const q4 = type === "qlora";
    return `# Kolistefre AI — ${q4 ? "QLoRA (4-bit)" : "LoRA"} Fine-Tuning Script
import torch
from datasets import load_dataset
from transformers import AutoModelForCausalLM, AutoTokenizer, TrainingArguments, Trainer${q4 ? ", BitsAndBytesConfig" : ""}
from peft import LoraConfig, get_peft_model${q4 ? ", prepare_model_for_kbit_training" : ""}

BASE_MODEL = "${model}"
DATASET_PATH = "${dataset}"
OUTPUT_DIR = "./kolistefre-coder-adapter"

tokenizer = AutoTokenizer.from_pretrained(BASE_MODEL)
tokenizer.pad_token = tokenizer.eos_token
${q4 ? `bnb = BitsAndBytesConfig(load_in_4bit=True, bnb_4bit_quant_type="nf4", bnb_4bit_compute_dtype=torch.bfloat16)
model = AutoModelForCausalLM.from_pretrained(BASE_MODEL, quantization_config=bnb, device_map="auto")
model = prepare_model_for_kbit_training(model)` : `model = AutoModelForCausalLM.from_pretrained(BASE_MODEL, torch_dtype=torch.bfloat16, device_map="auto")`}
model = get_peft_model(model, LoraConfig(r=${rank}, lora_alpha=${rank * 2}, lora_dropout=0.05, target_modules=["q_proj","k_proj","v_proj","o_proj"], task_type="CAUSAL_LM"))

ds = load_dataset("json", data_files=DATASET_PATH, split="train")
def tokenize(row):
    text = row.get("text") or f"### Instruction:\\n{row.get('instruction','')}\\n### Response:\\n{row.get('output','')}"
    tok = tokenizer(text, truncation=True, max_length=2048, padding="max_length")
    tok["labels"] = tok["input_ids"].copy()
    return tok

tok_ds = ds.map(tokenize, remove_columns=ds.column_names)
Trainer(
    model=model,
    args=TrainingArguments(output_dir=OUTPUT_DIR, num_train_epochs=${epochs}, per_device_train_batch_size=2, gradient_accumulation_steps=4, learning_rate=2e-4, logging_steps=10, save_strategy="epoch", bf16=torch.cuda.is_available()),
    train_dataset=tok_ds
).train()
model.save_pretrained(OUTPUT_DIR)`;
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
    downloadBlob(`kolistefre_${$("trainType").value}_script.py`, buildTrainingScript(), "text/x-python");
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
  renderProjectSelect();
  renderFileTabs();
  runPreview();
  renderBuildMessages();
  renderPromptMessages();
  renderTrainingScript();
  renderAgentRuns();
  updateCounters();
})();
