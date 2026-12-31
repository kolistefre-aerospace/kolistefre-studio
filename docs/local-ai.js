(function () {
  "use strict";

  const MODELS = [
    {
      id: "Qwen2.5-Coder-1.5B-Instruct-q4f16_1-MLC",
      label: "Qwen2.5 Coder 1.5B (Best for Code · ~1 GB)"
    },
    {
      id: "Llama-3.2-1B-Instruct-q4f16_1-MLC",
      label: "Llama 3.2 1B (Fast Chat · ~800 MB)"
    },
    {
      id: "Qwen2.5-0.5B-Instruct-q4f16_1-MLC",
      label: "Qwen2.5 0.5B (Lightest · ~400 MB)"
    }
  ];

  let engine = null;
  let loadedModelId = "";
  let loadingPromise = null;

  function isSupported() {
    return typeof navigator !== "undefined" && Boolean(navigator.gpu);
  }

  async function load(modelId, onProgress) {
    if (!isSupported()) {
      throw new Error("WebGPU is not supported in this browser. Use desktop Chrome/Edge with hardware acceleration enabled, or connect Ollama / an API endpoint.");
    }
    if (engine && loadedModelId === modelId) {
      return engine;
    }
    if (loadingPromise) {
      await loadingPromise;
      if (engine && loadedModelId === modelId) return engine;
    }

    loadingPromise = (async () => {
      if (onProgress) onProgress({ progress: 0.02, text: "Downloading WebLLM runtime…" });
      const webllm = await import("https://esm.run/@mlc-ai/web-llm");
      if (engine && typeof engine.unload === "function") {
        try { await engine.unload(); } catch (_) {}
      }
      engine = await webllm.CreateMLCEngine(modelId, {
        initProgressCallback: (report) => {
          if (onProgress) {
            onProgress({
              progress: typeof report.progress === "number" ? report.progress : 0,
              text: report.text || "Loading local model…"
            });
          }
        }
      });
      loadedModelId = modelId;
      return engine;
    })();

    try {
      return await loadingPromise;
    } finally {
      loadingPromise = null;
    }
  }

  async function chat(messages, options, onProgress) {
    const targetModel = options.model || loadedModelId || MODELS[0].id;
    const eng = await load(targetModel, onProgress);
    const reply = await eng.chat.completions.create({
      messages,
      temperature: options.temperature ?? 0.4,
      top_p: options.topP ?? 0.95,
      max_tokens: options.maxTokens ?? 1024,
      stream: false
    });
    return reply.choices?.[0]?.message?.content || "(Empty response)";
  }

  function getLoadedModelId() {
    return loadedModelId;
  }

  window.KolistefreLocalAI = {
    MODELS,
    isSupported,
    load,
    chat,
    getLoadedModelId
  };
})();
